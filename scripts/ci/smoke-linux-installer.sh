#!/usr/bin/env bash
set -euo pipefail

# Run only on a fresh hosted Linux runner, never on a developer machine.
if [[ "${RUNNER_ENVIRONMENT:-}" != github-hosted || "${RUNNER_OS:-}" != Linux ]]; then
  echo "The installer smoke test requires a hosted Linux runner." >&2
  exit 1
fi
shopt -s nullglob
packages=(installer/*.deb)
plugins=(plugin/curl-*.jar)
if [[ ${#packages[@]} != 1 || ${#plugins[@]} != 1 ]]; then
  echo "Expected one Debian package and one curl plugin." >&2
  exit 1
fi
deb=${packages[0]}
package=$(dpkg-deb -f "$deb" Package)
if dpkg-query -W "$package" >/dev/null 2>&1; then
  echo "Package is already installed" >&2
  exit 1
fi
sudo apt-get update -qq
sudo apt-get install -y xvfb xauth xdotool libgtk-3-0 curl "./$deb"
sha256sum "$deb"
dpkg-query -W "$package"
launcher=$(dpkg -L "$package" | grep '/bin/habiTv$')
[[ -x "$launcher" ]]
runtime=$(realpath "$(dirname "$launcher")/../lib/runtime")
grep -E '^JAVA_VERSION="21([.]|")' "$runtime/release"
unset JAVA_HOME JDK_HOME
profile=$(mktemp -d)
mkdir -p "$profile/habitv/plugins"
cp "${plugins[0]}" "$profile/habitv/plugins/"
export JAVA_TOOL_OPTIONS="-Duser.home=$profile -Dhabitv.update.enabled=false -Dhabitv.update.url=http://127.0.0.1:1/"
xvfb-run -a bash -euo pipefail -c '
  "$1" &
  gui=$!
  trap "kill $gui 2>/dev/null || true" EXIT
  visible=0
  for i in {1..60}; do
    kill -0 "$gui"
    if xdotool search --all --onlyvisible --pid "$gui" --name "^habiTv$" >/dev/null; then
      visible=$((visible + 1))
    else
      visible=0
    fi
    if (( visible >= 4 )); then
      grep -F "$2/lib/server/libjvm.so" "/proc/$gui/maps" >/dev/null
      echo "Installed GUI visible using the packaged runtime"
      exit 0
    fi
    sleep 1
  done
  echo "No visible HabiTV window" >&2
  exit 1
' smoke "$launcher" "$runtime"
python3 scripts/ci/smoke-download.py "${plugins[0]}" "$launcher"
