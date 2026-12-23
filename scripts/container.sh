#!/usr/bin/env bash
# Runs the containerized build on Linux and WSL; Windows uses container.bat.
# compose.yaml holds mounts, caches and environment; this script maps
# subcommands, sets the output directory and runs as the caller.
set -euo pipefail

cd "$(dirname "$0")/.."

SERVICE=build
IMAGE="${QLOGG_IMAGE:-qlogg-build:local}"

say() { printf '==> %s\n' "$1"; }
die() { printf '%s\n' "$1" >&2; exit 1; }

usage() {
  cat <<'USAGE'
usage: container.sh [--rebuild] [--out DIR] [command]

  (no command)   clean package -Pall-targets,sbom: archives, installers, packages
                 and the SBOM into dist/
  build          same as no command
  check [ARGS]   xvfb-run ./mvnw clean verify [ARGS] at 1280x1024: every test,
                 SWT included; stops after 90 minutes with exit status 124;
                 check -Pcoverage adds the coverage report
  clean          ./mvnw clean, and empty dist/
  shell          an interactive shell in the build image
  <anything>     run verbatim inside the image at the repository root

  --rebuild      rebuild the build image first
  --out DIR      write the archives to DIR instead of dist/

environment:
  QLOGG_IMAGE              build image name (default qlogg-build:local)
  QLOGG_CONTAINER_ENGINE   docker or podman (default: whichever is on PATH)
  QLOGG_OUT                output directory, as --out
  QLOGG_CONTAINER_DRYRUN   1: print the output directory and the compose run
                           line, and run nothing
USAGE
}

# Under MSYS a mount source must be a Windows path; container.bat handles that.
case "$(uname -s)" in
  MINGW* | MSYS* | CYGWIN*)
    die "run scripts/container.bat on Windows; this script is for Linux and WSL" ;;
esac

DRYRUN="${QLOGG_CONTAINER_DRYRUN:-}"
ENGINE="${QLOGG_CONTAINER_ENGINE:-}"
if [ -z "$ENGINE" ]; then
  for candidate in docker podman; do
    if command -v "$candidate" >/dev/null 2>&1; then ENGINE="$candidate"; break; fi
  done
fi
if [ "$DRYRUN" = 1 ]; then
  ENGINE="${ENGINE:-docker}"
else
  [ -n "$ENGINE" ] || die "no docker or podman on PATH"
  "$ENGINE" compose version >/dev/null 2>&1 \
    || die "$ENGINE has no compose support; install the compose plugin"
fi

REBUILD=0
OUT_DIR="${QLOGG_OUT:-dist}"
while [ $# -gt 0 ]; do
  case "$1" in
    --rebuild) REBUILD=1; shift ;;
    --out) [ $# -ge 2 ] || die "--out needs a directory"; OUT_DIR="$2"; shift 2 ;;
    --out=*) OUT_DIR="${1#--out=}"; shift ;;
    -h | --help) usage; exit 0 ;;
    *) break ;;
  esac
done

INTERACTIVE=0
SUB="${1:-build}"
CMD=()
case "$SUB" in
  # Empty: compose.yaml's command runs.
  build) ;;
  check) CMD=(timeout 90m xvfb-run -a -s "-screen 0 1280x1024x24" ./mvnw -B clean verify "${@:2}") ;;
  # dist/ is a mount source: empty it, never remove it.
  clean) CMD=(sh -c './mvnw -B clean && find dist -mindepth 1 -delete') ;;
  shell) CMD=(bash); INTERACTIVE=1 ;;
  *) CMD=("$@") ;;
esac

run=("$ENGINE" compose run --rm)
# compose refuses a TTY when either end is not a terminal.
if [ "$INTERACTIVE" -eq 0 ] && { [ ! -t 0 ] || [ ! -t 1 ]; }; then
  run+=(-T)
fi

if [ "$DRYRUN" = 1 ]; then
  printf 'QLOGG_OUT=%s\n' "$(realpath -m "$OUT_DIR")"
  printf '%q ' "${run[@]}" "$SERVICE" ${CMD[@]+"${CMD[@]}"}
  printf '\n'
  exit 0
fi

# A mount source must exist; one the engine creates belongs to root.
mkdir -p dist "$OUT_DIR"
QLOGG_OUT="$(cd "$OUT_DIR" && pwd)"
QLOGG_UID="$(id -u)"
QLOGG_GID="$(id -g)"
export QLOGG_OUT QLOGG_UID QLOGG_GID

# compose.yaml stamps the image with this label; a different or missing value
# means the image predates docker/Dockerfile.
LABEL=io.github.ajdailey.qlogg.dockerfile-sha256
QLOGG_DOCKERFILE_SHA256="$(sha256sum docker/Dockerfile | cut -d' ' -f1)"
export QLOGG_DOCKERFILE_SHA256

if [ "$REBUILD" -eq 1 ] || ! "$ENGINE" image inspect "$IMAGE" >/dev/null 2>&1; then
  say "Building $IMAGE"
  "$ENGINE" compose build "$SERVICE"
else
  built="$("$ENGINE" image inspect -f "{{index .Config.Labels \"$LABEL\"}}" "$IMAGE")"
  if [ "${built,,}" != "$QLOGG_DOCKERFILE_SHA256" ]; then
    say "Note: $IMAGE was not built from this docker/Dockerfile; --rebuild refreshes it"
  fi
fi

# A volume first mounted from an image without its directory, or written by a
# root run, keeps a root-owned 755 tree; open both caches to the caller.
if [ "$QLOGG_UID" != 0 ]; then
  "$ENGINE" compose run --rm -T --no-deps --user 0:0 --entrypoint chmod "$SERVICE" \
    -R a+rwX /opt/qlogg/.m2 /opt/qlogg/.cache/qlogg-build
fi

if [ "$SUB" = "build" ]; then
  say "Archives: $QLOGG_OUT"
fi

exec "${run[@]}" "$SERVICE" ${CMD[@]+"${CMD[@]}"}
