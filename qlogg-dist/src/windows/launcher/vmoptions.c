#include "vmoptions.h"

#include <stdio.h>

static int is_space(unsigned char c) {
  return c == ' ' || c == '\t' || c == '\r' || c == '\f' || c == '\v';
}

/*
 * Decodes UTF-8 to UTF-16 at out + *used and advances *used. Rejects overlong
 * forms, surrogates, code points over U+10FFFF and U+0000.
 */
static int decode(const unsigned char *s, size_t n, uint16_t *out, size_t *used) {
  size_t i = 0, k, extra;
  uint32_t c, min;

  while (i < n) {
    c = s[i++];
    if (c < 0x80) {
      extra = 0, min = 1;
    } else if ((c & 0xE0) == 0xC0) {
      c &= 0x1F, extra = 1, min = 0x80;
    } else if ((c & 0xF0) == 0xE0) {
      c &= 0x0F, extra = 2, min = 0x800;
    } else if ((c & 0xF8) == 0xF0) {
      c &= 0x07, extra = 3, min = 0x10000;
    } else {
      return 0;
    }
    if (n - i < extra) {
      return 0;
    }
    for (k = 0; k < extra; k++, i++) {
      if ((s[i] & 0xC0) != 0x80) {
        return 0;
      }
      c = c << 6 | (s[i] & 0x3F);
    }
    if (c < min || c > 0x10FFFF || (c >= 0xD800 && c <= 0xDFFF)) {
      return 0;
    }
    if (c >= 0x10000) {
      c -= 0x10000;
      out[(*used)++] = (uint16_t)(0xD800 | c >> 10);
      out[(*used)++] = (uint16_t)(0xDC00 | (c & 0x3FF));
    } else {
      out[(*used)++] = (uint16_t)c;
    }
  }
  return 1;
}

enum vmoptions_status vmoptions_parse(const unsigned char *bytes, size_t size,
                                      struct vmoptions *out, size_t *line) {
  size_t start = 0, end, first, last, used = 0, scratch;
  enum vmoptions_status status = VMOPTIONS_OK;

  out->count = 0;
  *line = 0;
  if (size > VMOPTIONS_MAX_BYTES) {
    return VMOPTIONS_TOO_LARGE;
  }
  if (size >= 3 && bytes[0] == 0xEF && bytes[1] == 0xBB && bytes[2] == 0xBF) {
    start = 3;
  }
  while (start < size) {
    ++*line;
    for (end = start; end < size && bytes[end] != '\n'; end++) {
    }
    last = end > start && bytes[end - 1] == '\r' ? end - 1 : end;
    if (last - start > VMOPTIONS_MAX_LINE) {
      status = VMOPTIONS_LINE_TOO_LONG;
      break;
    }
    for (first = start; first < last && is_space(bytes[first]); first++) {
    }
    while (last > first && is_space(bytes[last - 1])) {
      last--;
    }
    if (first == last || bytes[first] == '#') {
      /* A skipped line is still checked; its text is written past the options and dropped. */
      scratch = used;
      if (!decode(bytes + first, last - first, out->text, &scratch)) {
        status = VMOPTIONS_NOT_UTF8;
        break;
      }
    } else if (out->count == VMOPTIONS_MAX_OPTIONS) {
      status = VMOPTIONS_TOO_MANY;
      break;
    } else {
      out->option[out->count] = out->text + used;
      if (!decode(bytes + first, last - first, out->text, &used)) {
        status = VMOPTIONS_NOT_UTF8;
        break;
      }
      out->text[used++] = 0;
      out->line[out->count++] = *line;
    }
    start = end + 1;
  }
  if (status != VMOPTIONS_OK) {
    out->count = 0;
  } else {
    *line = 0;
  }
  return status;
}

/* Saturated KiB of a size over every bound. */
#define HUGE_KIB UINT64_MAX

/* The text after an ASCII prefix of s, or NULL when s does not start with it. */
static const uint16_t *after(const uint16_t *s, const char *prefix) {
  for (; *prefix; prefix++, s++) {
    if (*s != (unsigned char)*prefix) {
      return NULL;
    }
  }
  return s;
}

/* Multiplies with saturation at HUGE_KIB. */
static uint64_t times(uint64_t n, uint64_t factor) {
  return n > HUGE_KIB / factor ? HUGE_KIB : n * factor;
}

/* Parses digits with an optional k, m, g or t into KiB, rounded up; 0 when malformed. */
static int size_kib(const uint16_t *s, uint64_t *kib) {
  uint64_t n = 0;
  int digits = 0;

  for (; *s >= '0' && *s <= '9'; s++, digits++) {
    n = times(n, 10);
    n = n > HUGE_KIB - 9 ? HUGE_KIB : n + (uint64_t)(*s - '0');
  }
  if (digits == 0) {
    return 0;
  }
  switch (*s) {
  case 0:
    *kib = n == HUGE_KIB ? n : (n + 1023) / 1024;
    return 1;
  case 'k':
  case 'K':
    *kib = n;
    break;
  case 'm':
  case 'M':
    *kib = times(n, 1024);
    break;
  case 'g':
  case 'G':
    *kib = times(n, 1024 * 1024);
    break;
  case 't':
  case 'T':
    *kib = times(n, 1024 * 1024 * 1024);
    break;
  default:
    return 0;
  }
  return s[1] == 0;
}

/* Parses digits with an optional fraction into thousandths, saturated; 0 when malformed. */
static int percent_milli(const uint16_t *s, uint64_t *milli) {
  uint64_t n = 0, scale = 1000;
  int digits = 0;

  for (; *s >= '0' && *s <= '9'; s++, digits++) {
    n = n >= 1000000 ? n : n * 10 + (uint64_t)(*s - '0');
  }
  if (digits == 0) {
    return 0;
  }
  n *= 1000;
  if (*s == '.') {
    for (s++, digits = 0; *s >= '0' && *s <= '9'; s++, digits++) {
      scale /= 10;
      n += scale * (uint64_t)(*s - '0');
    }
    if (digits == 0) {
      return 0;
    }
  }
  *milli = n;
  return *s == 0;
}

/* Writes "<option> <text>" to reason, the option in ASCII with '?' for other chars. */
static void describe(char *reason, size_t reason_size, const uint16_t *option, const char *text) {
  char shown[84];
  size_t i;

  for (i = 0; option[i] && i < 80; i++) {
    shown[i] = option[i] < 0x80 ? (char)option[i] : '?';
  }
  if (option[i]) {
    shown[i++] = '.', shown[i++] = '.', shown[i++] = '.';
  }
  shown[i] = 0;
  snprintf(reason, reason_size, "%s %s", shown, text);
}

enum vmoptions_status vmoptions_check(const struct vmoptions *options, uint64_t ram_kib,
                                      size_t *line, char *reason, size_t reason_size) {
  static const char not_size[] = "is not a size: digits with an optional k, m, g or t";
  static const char not_percent[] = "is not a percentage: digits with an optional fraction";
  char range[96];
  const uint16_t *value;
  uint64_t kib, milli, heap = 0, heap_milli = VMOPTIONS_HEAP_PERCENT * 1000, start = 0;
  size_t i, start_at = 0;

  for (i = 0; i < options->count; i++) {
    *line = options->line[i];
    if ((value = after(options->option[i], "-Xmx"))) {
      if (!size_kib(value, &kib)) {
        describe(reason, reason_size, options->option[i], not_size);
        return VMOPTIONS_BAD_VALUE;
      }
      if (kib < VMOPTIONS_MIN_HEAP_KIB || (ram_kib && kib > ram_kib)) {
        if (ram_kib) {
          snprintf(range, sizeof range, "is out of range: %dm to %lum", VMOPTIONS_MIN_HEAP_KIB / 1024,
                   (unsigned long)(ram_kib / 1024));
        } else {
          snprintf(range, sizeof range, "is out of range: at least %dm",
                   VMOPTIONS_MIN_HEAP_KIB / 1024);
        }
        describe(reason, reason_size, options->option[i], range);
        return VMOPTIONS_OUT_OF_RANGE;
      }
      heap = kib;
    } else if ((value = after(options->option[i], "-Xms")) ||
               (value = after(options->option[i], "-XX:MaxDirectMemorySize="))) {
      if (!size_kib(value, &kib)) {
        describe(reason, reason_size, options->option[i], not_size);
        return VMOPTIONS_BAD_VALUE;
      }
      if (ram_kib && kib > ram_kib) {
        snprintf(range, sizeof range, "is out of range: at most %lum, the physical memory",
                 (unsigned long)(ram_kib / 1024));
        describe(reason, reason_size, options->option[i], range);
        return VMOPTIONS_OUT_OF_RANGE;
      }
      if (options->option[i][2] == 'm') {
        start = kib;
        start_at = i + 1;
      }
    } else if ((value = after(options->option[i], "-XX:MaxRAMPercentage=")) ||
               (value = after(options->option[i], "-XX:InitialRAMPercentage="))) {
      if (!percent_milli(value, &milli)) {
        describe(reason, reason_size, options->option[i], not_percent);
        return VMOPTIONS_BAD_VALUE;
      }
      if (milli < VMOPTIONS_MIN_PERCENT * 1000 || milli > VMOPTIONS_MAX_PERCENT * 1000) {
        snprintf(range, sizeof range, "is out of range: %d to %d", VMOPTIONS_MIN_PERCENT,
                 VMOPTIONS_MAX_PERCENT);
        describe(reason, reason_size, options->option[i], range);
        return VMOPTIONS_OUT_OF_RANGE;
      }
      if (options->option[i][4] == 'M') {
        heap_milli = milli;
      }
    }
  }
  if (heap == 0 && ram_kib) {
    heap = ram_kib * heap_milli / 100000;
  }
  if (start_at && heap && start > heap) {
    *line = options->line[start_at - 1];
    snprintf(range, sizeof range, "is out of range: at most %lum, the maximum heap",
             (unsigned long)(heap / 1024));
    describe(reason, reason_size, options->option[start_at - 1], range);
    return VMOPTIONS_OUT_OF_RANGE;
  }
  *line = 0;
  return VMOPTIONS_OK;
}
