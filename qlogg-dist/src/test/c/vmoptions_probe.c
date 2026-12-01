/*
 * Run by VmOptionsTest: parses the file named by argv[1] with vmoptions_parse
 * and, given argv[2], checks it with vmoptions_check and that many KiB of
 * physical memory. Prints "status <status> line <line>", then the reason of a
 * failed check, or one line per option: its line number and its UTF-16 units
 * in hex.
 */
#include <stdio.h>
#include <stdlib.h>

#include "vmoptions.h"

static unsigned char bytes[VMOPTIONS_MAX_BYTES * 2];
static struct vmoptions parsed;

int main(int argc, char **argv) {
  FILE *file;
  size_t size, line, i;
  const uint16_t *unit;
  enum vmoptions_status status;
  char reason[256];

  if (argc < 2 || argc > 3 || !(file = fopen(argv[1], "rb"))) {
    return 2;
  }
  size = fread(bytes, 1, sizeof bytes, file);
  fclose(file);
  status = vmoptions_parse(bytes, size, &parsed, &line);
  if (status == VMOPTIONS_OK && argc == 3) {
    status = vmoptions_check(&parsed, strtoull(argv[2], NULL, 10), &line, reason, sizeof reason);
  }
  printf("status %d line %lu\n", (int)status, (unsigned long)line);
  if (status != VMOPTIONS_OK) {
    if (status == VMOPTIONS_BAD_VALUE || status == VMOPTIONS_OUT_OF_RANGE) {
      printf("%s\n", reason);
    }
    return 0;
  }
  for (i = 0; i < parsed.count; i++) {
    printf("%lu", (unsigned long)parsed.line[i]);
    for (unit = parsed.option[i]; *unit; unit++) {
      printf(" %04x", *unit);
    }
    printf("\n");
  }
  return 0;
}
