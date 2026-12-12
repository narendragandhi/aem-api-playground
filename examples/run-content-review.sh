#!/usr/bin/env bash
set -euo pipefail

usage() {
    printf '%s\n' 'Usage: bash examples/run-content-review.sh [--no-build] [--release]' \
        'Run the content review or multilingual release demo against a temporary emulator.' \
        'Use --no-build to reuse the packaged CLI jar.'
}

build=true
release=false
for option in "$@"; do
    case "$option" in
        --no-build) build=false ;;
        --release) release=true ;;
        -h|--help) usage; exit 0 ;;
        *) usage >&2; exit 2 ;;
    esac
done

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
jar=target/aem-api-1.0.0.jar
for dependency in java curl; do
    if ! command -v "$dependency" >/dev/null; then
        printf 'Missing required command: %s\n' "$dependency" >&2
        exit 1
    fi
done
if "$build"; then
    if command -v mvn >/dev/null; then
        mvn -q -DskipTests package
    else
        ./mvnw -q -DskipTests package
    fi
fi
if [[ ! -f "$jar" ]]; then
    printf 'CLI jar missing. Run without --no-build to build it.\n' >&2
    exit 1
fi

run_dir=$(mktemp -d "${TMPDIR:-/tmp}/aem-content-review.XXXXXX")
emulator_pid=
cleanup() {
    local status=$?
    if [[ -n "$emulator_pid" ]]; then
        kill "$emulator_pid" 2>/dev/null || true
        wait "$emulator_pid" 2>/dev/null || true
    fi
    if (( status != 0 )) && [[ -s "$run_dir/emulator.log" ]]; then
        cat "$run_dir/emulator.log" >&2
    fi
    rm -r -- "$run_dir"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

mkdir -p "$run_dir/home"
export XDG_CONFIG_HOME="$run_dir/config"
export XDG_DATA_HOME="$run_dir/data"
export XDG_CACHE_HOME="$run_dir/cache"
unset AEM_API_ENV AEM_API_ACCESS_TOKEN AEM_API_USER AEM_API_PASSWORD
cli=(java "-Duser.home=$run_dir/home" -jar "$jar")

seed=examples/content-review-seed.json
if "$release"; then
    seed=examples/release-readiness-seed.json
fi
"${cli[@]}" emulator --port 0 --seed "$seed" > "$run_dir/emulator.log" 2>&1 &
emulator_pid=$!
endpoint=
for (( attempt = 0; attempt < 50; attempt++ )); do
    if ! kill -0 "$emulator_pid" 2>/dev/null; then
        printf 'Emulator exited during startup.\n' >&2
        exit 1
    fi
    url=$(sed -n 's/^AEM emulator listening at //p' "$run_dir/emulator.log")
    if [[ "$url" =~ ^http://127\.0\.0\.1:[0-9]+$ ]] &&
        curl --noproxy '*' --fail --silent --max-time 1 "$url/_aem/health" >/dev/null; then
        endpoint=$url
        break
    fi
    sleep 0.2
done
if [[ -z "$endpoint" ]]; then
    printf 'Timed out waiting for the emulator.\n' >&2
    exit 1
fi
export AEM_API_URL="$endpoint"

run_review() {
    local label=$1 expected=$2 output
    shift 2
    printf '\n%s\n' "$label"
    if ! output=$("${cli[@]}" recipe content-review --path /content/review-demo "$@"); then
        printf '%s\n' "$output" >&2
        return 1
    fi
    printf '%s\n' "$output"
    if [[ "$output" != *"Reviewed 2 pages, 1 with missing titles, $expected updated"* ]]; then
        printf 'Unexpected review summary. Expected %s updates.\n' "$expected" >&2
        return 1
    fi
}

printf 'AEM emulator ready at %s\n' "$AEM_API_URL"
if "$release"; then
    preflight=("${cli[@]}" recipe release-readiness --source /content/release-demo/en
        --target /content/release-demo/fr --map /content/dam/release-demo/handbook.ditamap
        --preset aemsite --screens-location /content/screens/release-demo/locations/paris)
    if blocked=$("${preflight[@]}" 2>&1); then
        printf 'Expected preflight to block the release.\n' >&2
        exit 1
    fi
    printf '\n%s\n' "$blocked"
    if [[ "$blocked" != *"Missing language copy: /content/release-demo/fr/help"* ]]; then
        exit 1
    fi
    printf '\nAdding the missing page to the local fixture\n'
    "${cli[@]}" jcr save --path /content/release-demo/fr/help --prop jcr:primaryType=cq:Page
    rerun=$("${preflight[@]}")
    printf '\n%s\n' "$rerun"
    [[ "$rerun" == *"Release preflight passed"* ]]
    exit
fi
run_review 'Preview' 0
run_review 'Apply' 2 --apply
run_review 'Rerun' 0 --apply
