/*
 * qlogg.exe: Windows launcher for QLogg. Loads jvm.dll and starts the JVM
 * inside this process (JNI_CreateJavaVM), then calls the bootstrap's main.
 *
 * Why a native launcher instead of java.exe or a wrapper:
 * - Task Manager and the taskbar show qlogg.exe with QLogg's icon and name;
 *   a launcher that starts javaw.exe shows "OpenJDK Platform binary".
 * - One build per architecture (x64, arm64), so arm64 runs without emulation.
 * - Arguments are read as UTF-16 (GetCommandLineW, split by the C runtime)
 *   and handed to Java as strings with no ANSI conversion, so file names
 *   outside the ANSI code page open exactly; java.exe and the jpackage
 *   launcher convert them lossily.
 *
 * Java: runtime\ beside this exe, else %JAVA_HOME%, else javaw.exe on %PATH%;
 * Java 21 or later, 64-bit, the same architecture as this exe. With none, a
 * dialog names the places searched.
 *
 * Built on Linux x86_64 by qlogg-dist with the pinned llvm-mingw toolchain;
 * the output is byte-reproducible (no linker timestamp, PeTimestamp restamps).
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>

#define MAX_PATH_W 32768
#define MAIN_CLASS "io/github/ajdailey/qlogg/bootstrap/Main"

#if defined(__aarch64__)
#define ARCH L"ARM64"
#else
#define ARCH L"x64"
#endif

typedef jint(JNICALL *CreateJavaVM)(JavaVM **, void **, void *);
typedef jint(JNICALL *GetDefaultJavaVMInitArgs)(void *);

/* The options bin/qlogg and qlogg.cmd pass. */
static const char *const OPTIONS[] = {
    "--enable-native-access=ALL-UNNAMED",
    "-XX:MaxRAMPercentage=50",
    "-Xms64m",
    "-XX:GCTimeRatio=1",
};
#define OPTION_COUNT (sizeof OPTIONS / sizeof *OPTIONS)

/* The folder holding this exe, without a trailing backslash. */
static wchar_t exe_dir[MAX_PATH_W];

/* Reads an environment variable into value; false when unset, empty or too long. */
static BOOL get_env(const wchar_t *name, wchar_t *value) {
  DWORD n = GetEnvironmentVariableW(name, value, MAX_PATH_W);
  return n > 0 && n < MAX_PATH_W;
}

/*
 * Loads <home>\bin\server\jvm.dll. A DLL of another architecture fails to
 * load, and JNI_GetDefaultJavaVMInitArgs rejects JNI_VERSION_21 below Java 21.
 */
static HMODULE load_jvm(const wchar_t *home) {
  wchar_t bin[MAX_PATH_W], dll[MAX_PATH_W];
  GetDefaultJavaVMInitArgs defaults;
  JavaVMInitArgs args;
  HMODULE jvm;

  if (swprintf(bin, MAX_PATH_W, L"%ls\\bin", home) < 0 ||
      swprintf(dll, MAX_PATH_W, L"%ls\\server\\jvm.dll", bin) < 0 ||
      GetFileAttributesW(dll) == INVALID_FILE_ATTRIBUTES) {
    return NULL;
  }
  /* jvm.dll links the C runtime DLLs in bin. */
  SetDllDirectoryW(bin);
  jvm = LoadLibraryExW(dll, NULL, LOAD_WITH_ALTERED_SEARCH_PATH);
  SetDllDirectoryW(NULL);
  if (!jvm) {
    return NULL;
  }
  defaults = (GetDefaultJavaVMInitArgs)(void *)GetProcAddress(jvm, "JNI_GetDefaultJavaVMInitArgs");
  args.version = JNI_VERSION_21;
  if (!defaults || defaults(&args) != JNI_OK) {
    FreeLibrary(jvm);
    return NULL;
  }
  return jvm;
}

/* Tries each folder on PATH that holds javaw.exe, taking its parent as the Java home. */
static HMODULE load_jvm_from_path(void) {
  wchar_t path[MAX_PATH_W], javaw[MAX_PATH_W];
  wchar_t *entry, *next, *slash;
  HMODULE jvm;
  size_t n;

  if (!get_env(L"PATH", path)) {
    return NULL;
  }
  for (entry = wcstok(path, L";", &next); entry; entry = wcstok(NULL, L";", &next)) {
    n = wcslen(entry);
    while (n > 0 && (entry[n - 1] == L'\\' || entry[n - 1] == L'"')) {
      entry[--n] = 0;
    }
    if (*entry == L'"') {
      entry++;
    }
    if (swprintf(javaw, MAX_PATH_W, L"%ls\\javaw.exe", entry) < 0 ||
        GetFileAttributesW(javaw) == INVALID_FILE_ATTRIBUTES) {
      continue;
    }
    slash = wcsrchr(entry, L'\\');
    if (!slash) {
      continue;
    }
    *slash = 0;
    if ((jvm = load_jvm(entry))) {
      return jvm;
    }
  }
  return NULL;
}

static HMODULE find_jvm(void) {
  wchar_t home[MAX_PATH_W];
  HMODULE jvm;

  if (swprintf(home, MAX_PATH_W, L"%ls\\runtime", exe_dir) >= 0 && (jvm = load_jvm(home))) {
    return jvm;
  }
  if (get_env(L"JAVA_HOME", home) && (jvm = load_jvm(home))) {
    return jvm;
  }
  return load_jvm_from_path();
}

/*
 * -Djava.class.path=<exe dir>\lib\qlogg.jar. The JVM reads options in the
 * ANSI code page, so a path outside it takes its 8.3 short form.
 */
static char *class_path_option(void) {
  static const char prefix[] = "-Djava.class.path=";
  static char option[sizeof prefix + MAX_PATH_W * 2];
  wchar_t jar[MAX_PATH_W], short_jar[MAX_PATH_W];
  const wchar_t *use = jar;
  BOOL lossy = FALSE;
  DWORD n;

  swprintf(jar, MAX_PATH_W, L"%ls\\lib\\qlogg.jar", exe_dir);
  WideCharToMultiByte(CP_ACP, WC_NO_BEST_FIT_CHARS, jar, -1, NULL, 0, NULL, &lossy);
  if (lossy) {
    n = GetShortPathNameW(jar, short_jar, MAX_PATH_W);
    if (n > 0 && n < MAX_PATH_W) {
      use = short_jar;
    }
  }
  memcpy(option, prefix, sizeof prefix);
  WideCharToMultiByte(CP_ACP, 0, use, -1, option + sizeof prefix - 1, MAX_PATH_W * 2, NULL, NULL);
  return option;
}

static int error(const wchar_t *message) {
  MessageBoxW(NULL, message, L"QLogg", MB_OK | MB_ICONERROR);
  return 1;
}

/* Builds main's String[] from the C runtime's split of the UTF-16 command line. */
static jobjectArray main_args(JNIEnv *env) {
  jclass string = (*env)->FindClass(env, "java/lang/String");
  jobjectArray args;
  jstring arg;
  int i;

  if (!string) {
    return NULL;
  }
  args = (*env)->NewObjectArray(env, __argc > 1 ? __argc - 1 : 0, string, NULL);
  for (i = 1; args && i < __argc; i++) {
    arg = (*env)->NewString(env, (const jchar *)__wargv[i], (jsize)wcslen(__wargv[i]));
    if (!arg) {
      return NULL;
    }
    (*env)->SetObjectArrayElement(env, args, i - 1, arg);
    (*env)->DeleteLocalRef(env, arg);
  }
  return args;
}

int WINAPI wWinMain(HINSTANCE instance, HINSTANCE previous, PWSTR command_line, int show) {
  JavaVMOption options[OPTION_COUNT + 1];
  JavaVMInitArgs init;
  CreateJavaVM create;
  JavaVM *vm;
  JNIEnv *env;
  HMODULE jvm;
  jclass main;
  jmethodID method;
  jobjectArray args;
  wchar_t *slash;
  size_t i;
  int status = 0;
  (void)instance, (void)previous, (void)command_line, (void)show;

  if (GetModuleFileNameW(NULL, exe_dir, MAX_PATH_W) >= MAX_PATH_W ||
      !(slash = wcsrchr(exe_dir, L'\\'))) {
    return error(L"QLogg cannot read the path of qlogg.exe.");
  }
  *slash = 0;
  jvm = find_jvm();
  if (!jvm) {
    return error(L"QLogg needs an " ARCH L" Java 21 or later. None was found in the runtime "
                 L"folder beside qlogg.exe, in JAVA_HOME or on PATH.");
  }
  for (i = 0; i < OPTION_COUNT; i++) {
    options[i].optionString = (char *)OPTIONS[i];
    options[i].extraInfo = NULL;
  }
  options[i].optionString = class_path_option();
  options[i].extraInfo = NULL;
  init.version = JNI_VERSION_21;
  init.nOptions = OPTION_COUNT + 1;
  init.options = options;
  init.ignoreUnrecognized = JNI_FALSE;
  create = (CreateJavaVM)(void *)GetProcAddress(jvm, "JNI_CreateJavaVM");
  if (!create || create(&vm, (void **)&env, &init) != JNI_OK) {
    return error(L"QLogg could not start Java.");
  }

  /* main runs on this thread; a failure leaves its exception pending. */
  args = main_args(env);
  main = args ? (*env)->FindClass(env, MAIN_CLASS) : NULL;
  method = main ? (*env)->GetStaticMethodID(env, main, "main", "([Ljava/lang/String;)V") : NULL;
  if (method) {
    (*env)->CallStaticVoidMethod(env, main, method, args);
  }
  if ((*env)->ExceptionCheck(env)) {
    (*env)->ExceptionDescribe(env);
    status = 1;
  }
  /* Waits for the non-daemon threads; System.exit ends the process before it returns. */
  (*vm)->DestroyJavaVM(vm);
  return status;
}
