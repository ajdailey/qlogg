/*
 * Parser for qlogg.vmoptions, the JVM options file beside qlogg.exe. Plain
 * C11 with no Windows header, so VmOptionsTest compiles it for the build host.
 */
#ifndef QLOGG_VMOPTIONS_H
#define QLOGG_VMOPTIONS_H

#include <stddef.h>
#include <stdint.h>

/* Largest file read, in bytes. */
#define VMOPTIONS_MAX_BYTES 65536
/* Longest line, in bytes without its line break. */
#define VMOPTIONS_MAX_LINE 4096
/* Most options in one file. */
#define VMOPTIONS_MAX_OPTIONS 256
/* Smallest -Xmx, in KiB. */
#define VMOPTIONS_MIN_HEAP_KIB (128 * 1024)
/* Range of -XX:MaxRAMPercentage and -XX:InitialRAMPercentage. */
#define VMOPTIONS_MIN_PERCENT 1
#define VMOPTIONS_MAX_PERCENT 90
/* The launchers' built-in -XX:MaxRAMPercentage. */
#define VMOPTIONS_HEAP_PERCENT 50

enum vmoptions_status {
  VMOPTIONS_OK,
  VMOPTIONS_TOO_LARGE,
  VMOPTIONS_LINE_TOO_LONG,
  VMOPTIONS_NOT_UTF8,
  VMOPTIONS_TOO_MANY,
  VMOPTIONS_BAD_VALUE,
  VMOPTIONS_OUT_OF_RANGE,
};

struct vmoptions {
  size_t count;
  /* Each option as NUL-terminated UTF-16, pointing into text. */
  const uint16_t *option[VMOPTIONS_MAX_OPTIONS];
  /* The 1-based line of each option. */
  size_t line[VMOPTIONS_MAX_OPTIONS];
  /* A UTF-8 byte gives at most one UTF-16 unit; each option adds a NUL. */
  uint16_t text[VMOPTIONS_MAX_BYTES + VMOPTIONS_MAX_OPTIONS];
};

/*
 * Parses size bytes of UTF-8, with or without a BOM. Lines end at LF, with an
 * optional CR before it. Spaces, tabs, CR, FF and VT around a line are
 * dropped; an empty line or one starting with '#' is skipped; every other line
 * is one option, taken as written. Every line, comments included, must be
 * UTF-8 without U+0000 and at most VMOPTIONS_MAX_LINE bytes. On failure *line
 * is the 1-based line at fault, or 0 for VMOPTIONS_TOO_LARGE, and out holds
 * no options.
 */
enum vmoptions_status vmoptions_parse(const unsigned char *bytes, size_t size,
                                      struct vmoptions *out, size_t *line);

/*
 * Checks the memory options of a parsed file against ram_kib, the physical
 * memory in KiB, or 0 when unknown, which drops each physical-memory bound.
 * -Xmx, -Xms and -XX:MaxDirectMemorySize= take digits with an optional k, m,
 * g or t (either case), compared in KiB rounded up; -XX:MaxRAMPercentage= and
 * -XX:InitialRAMPercentage= take digits with an optional fraction. Bounds:
 * -Xmx 128m to the physical memory; -Xms at most the physical memory and, for
 * the last -Xms, the maximum heap (the last -Xmx, else the last
 * -XX:MaxRAMPercentage= or 50% of the physical memory); each percentage 1 to
 * 90; -XX:MaxDirectMemorySize= at most the physical memory. A malformed value
 * returns VMOPTIONS_BAD_VALUE and one out of bounds VMOPTIONS_OUT_OF_RANGE,
 * with *line set and the ASCII reason, which names the option and the range,
 * in reason.
 */
enum vmoptions_status vmoptions_check(const struct vmoptions *options, uint64_t ram_kib,
                                      size_t *line, char *reason, size_t reason_size);

#endif
