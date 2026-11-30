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
 * - The jar path reaches Java the same way, so QLogg starts from a folder
 *   outside the ANSI code page with no 8.3 short name; java.exe reads -jar
 *   and -cp in that code page.
 *
 * Java: runtime\ beside this exe, else %JAVA_HOME%, else javaw.exe on %PATH%;
 * Java 21 or later, 64-bit, the same architecture as this exe. With none, a
 * dialog names the places searched. A URLClassLoader over lib\qlogg.jar,
 * built through JNI, loads the bootstrap's main.
 *
 * Built on Linux x86_64 by qlogg-dist with the pinned llvm-mingw toolchain;
 * the output is byte-reproducible (no linker timestamp, PeTimestamp restamps).
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <jni.h>
#include <stdarg.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>

#define MAX_PATH_W 32768
#define MAIN_CLASS "io.github.ajdailey.qlogg.bootstrap.Main"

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
 * -Djava.class.path=<system directory>\qlogg-none.jar, a file that does not
 * exist. With no class path the application class loader searches the
 * current directory, where a planted class would run when the JDK looks a
 * name up through that loader (java.util.logging.manager).
 */
static char *class_path_option(void) {
  static const char prefix[] = "-Djava.class.path=";
  static const char none[] = "\\qlogg-none.jar";
  static char option[sizeof prefix - 1 + MAX_PATH + sizeof none];
  UINT n;

  memcpy(option, prefix, sizeof prefix - 1);
  n = GetSystemDirectoryA(option + sizeof prefix - 1, MAX_PATH);
  if (n == 0 || n >= MAX_PATH) {
    return NULL;
  }
  memcpy(option + sizeof prefix - 1 + n, none, sizeof none);
  return option;
}

/* Calls a static method returning an object; NULL with an exception pending on failure. */
static jobject call_static(JNIEnv *env, const char *type, const char *name, const char *signature,
                           ...) {
  jclass class = (*env)->FindClass(env, type);
  jmethodID method = class ? (*env)->GetStaticMethodID(env, class, name, signature) : NULL;
  jobject result = NULL;
  va_list args;

  if (method) {
    va_start(args, signature);
    result = (*env)->CallStaticObjectMethodV(env, class, method, args);
    va_end(args);
  }
  return result;
}

/* Calls an instance method returning an object; NULL with an exception pending on failure. */
static jobject call(JNIEnv *env, jobject object, const char *name, const char *signature, ...) {
  jmethodID method = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, object), name, signature);
  jobject result = NULL;
  va_list args;

  if (method) {
    va_start(args, signature);
    result = (*env)->CallObjectMethodV(env, object, method, args);
    va_end(args);
  }
  return result;
}

/* Constructs an object; NULL with an exception pending on failure. */
static jobject construct(JNIEnv *env, const char *type, const char *signature, ...) {
  jclass class = (*env)->FindClass(env, type);
  jmethodID method = class ? (*env)->GetMethodID(env, class, "<init>", signature) : NULL;
  jobject result = NULL;
  va_list args;

  if (method) {
    va_start(args, signature);
    result = (*env)->NewObjectV(env, class, method, args);
    va_end(args);
  }
  return result;
}

/*
 * Loads MAIN_CLASS through a URLClassLoader over new File(<exe dir>\lib\qlogg.jar)
 * .toURI().toURL(), with the platform class loader as parent, and makes that
 * loader the thread's context class loader. The path is a String built from
 * UTF-16, so no code page applies. NULL with an exception pending on failure.
 */
static jclass load_main(JNIEnv *env) {
  wchar_t jar[MAX_PATH_W];
  jobject value, urls, loader;
  jmethodID set_loader;
  jclass url;
  int n = swprintf(jar, MAX_PATH_W, L"%ls\\lib\\qlogg.jar", exe_dir);

  if (n < 0 || !(value = (*env)->NewString(env, (const jchar *)jar, n)) ||
      !(value = construct(env, "java/io/File", "(Ljava/lang/String;)V", value)) ||
      !(value = call(env, value, "toURI", "()Ljava/net/URI;")) ||
      !(value = call(env, value, "toURL", "()Ljava/net/URL;")) ||
      !(url = (*env)->FindClass(env, "java/net/URL")) ||
      !(urls = (*env)->NewObjectArray(env, 1, url, value)) ||
      !(value = call_static(env, "java/lang/ClassLoader", "getPlatformClassLoader",
                            "()Ljava/lang/ClassLoader;")) ||
      !(loader = construct(env, "java/net/URLClassLoader",
                           "([Ljava/net/URL;Ljava/lang/ClassLoader;)V", urls, value)) ||
      !(value = call_static(env, "java/lang/Thread", "currentThread", "()Ljava/lang/Thread;")) ||
      !(set_loader = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, value),
                                         "setContextClassLoader", "(Ljava/lang/ClassLoader;)V"))) {
    return NULL;
  }
  (*env)->CallVoidMethod(env, value, set_loader, loader);
  if ((*env)->ExceptionCheck(env)) {
    return NULL;
  }
  return (jclass)call_static(env, "java/lang/Class", "forName",
                             "(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;",
                             (*env)->NewStringUTF(env, MAIN_CLASS), JNI_TRUE, loader);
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
  if (!(options[i].optionString = class_path_option())) {
    return error(L"QLogg cannot read the Windows system directory.");
  }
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
  main = args ? load_main(env) : NULL;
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
