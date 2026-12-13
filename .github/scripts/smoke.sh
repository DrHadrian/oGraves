#!/usr/bin/env bash
# Boots a real server with the plugin, runs /grave commands from the console and checks the log.
# Usage: smoke.sh [gradle task] [run directory] [log file]
#   smoke.sh                                    Paper (runServer, run/, server.log)
#   smoke.sh runFolia run-folia folia.log       Folia
set -u
TASK=${1:-runServer}
RUN_DIR=${2:-run}
LOG=${3:-server.log}
rm -f in "$LOG"; mkdir -p "$RUN_DIR"; echo "eula=true" > "$RUN_DIR/eula.txt"
mkfifo in
./gradlew "$TASK" --no-daemon < in > "$LOG" 2>&1 &
GRADLE=$!
exec 3> in

fail=0
check() { # description, pattern
  if grep -Eq "$2" "$LOG"; then echo "::notice title=smoke ok::$1"; else echo "::error title=smoke FAILED::$1 (pattern: $2)"; fail=1; fi
}
send() { echo "$1" >&3; sleep "${2:-4}"; }

for i in $(seq 1 90); do
  if grep -q 'Done (' "$LOG"; then break; fi
  if ! kill -0 "$GRADLE" 2>/dev/null; then break; fi
  sleep 5
done
if ! grep -q 'Done (' "$LOG"; then
  TAIL=$(tail -n 25 "$LOG" | cut -c1-200 | sed 's/%/%25/g' | awk '{printf "%s%%0A", $0}')
  echo "::error title=smoke FAILED::server did not finish starting. Log tail:%0A${TAIL}"; exit 1
fi

send "grave"
send "grave help"
send "grave info"
send "grave version"
send "grave status" 8
send "grave reload" 6
send "grave storage migrate sqlite yaml" 8
send "grave storage migrate sqlite sqlite"
# What the "switch now" button does: the reload opens YAML off the global thread and answers when it is in.
sed -i -E 's/^(  type: *)sqlite/\1yaml/' "$RUN_DIR/plugins/oGraves/config.yml"
send "grave reload" 8
send "grave inspect"
send "grave status" 8
send "grave bogus"
send "stop" 2
exec 3>&-
wait "$GRADLE"

check "plugin enabled" 'Enabling oGraves v[0-9]'
check "help lists commands" 'Graves » Commands'
check "version output" 'Graves » oGraves [^ ]*[0-9][^ ]* on .* by '
check "status header" 'Graves » Status'
check "status summary" 'OK: [0-9]+ · Warnings: [0-9]+ · Failed: 0'
# A warning (e.g. a default setting the plugin points out) makes reload answer "Reloaded with N problems": fine here,
# failed checks are caught below.
check "reload answered" 'Configuration and language files reloaded|Reloaded with [0-9]+ problems'
check "reload checks ran" 'Reload checks: [0-9]+ OK'
check "migration verified" 'Copied and verified [0-9]+ records'
check "same-type refused" 'Source and target storage are the same'
check "reload switched to YAML" 'Using YAML storage'
if [ "$(grep -Ec 'Reload checks: [0-9]+ OK' "$LOG")" -lt 2 ]; then
  echo "::error title=smoke FAILED::the reload after switching to YAML did not answer"; fail=1
fi
check "player-only message" 'Only players can use this command'
if grep -Eq 'Failed: [1-9]|(Startup|Reload) checks: .* [1-9][0-9]* failed' "$LOG"; then
  echo "::error title=smoke FAILED::a startup, reload or status check failed"; fail=1
fi
if grep -q 'Error occurred while enabling oGraves' "$LOG"; then
  echo "::error title=smoke FAILED::oGraves failed to enable"; fail=1
fi
if grep -E 'ERROR|Exception' "$LOG" | grep -Ei 'oGraves|de\.drhadrian\.oGraves' | grep -v 'Unknown or incomplete command' ; then
  echo "::error title=smoke FAILED::errors in the server log"; fail=1
fi
# A stack trace through our code (e.g. a Folia thread check) fails the run even if its first line doesn't name us.
if grep -E '^\s+at de\.drhadrian\.oGraves\.' "$LOG" | head -n 20 | grep . ; then
  echo "::error title=smoke FAILED::a stack trace in the server log goes through oGraves"; fail=1
fi
if [ "$fail" != 0 ]; then
  sed -n '/Done (/,$p' "$LOG" | cut -c1-170 | head -n 72 > after.log
  n=0
  while IFS= read -r chunk; do
    n=$((n+1))
    echo "::notice title=log part $n::$chunk"
  done < <(awk 'BEGIN{ORS=""} {gsub(/%/,"%25"); printf "%s%%0A", $0; if (NR%8==0) print "\n"} END{print "\n"}' after.log)
fi
echo "---- relevant log ----"
grep -E 'oGraves|Graves »|Status|Failed:|storage' "$LOG" | tail -n 80
exit $fail
