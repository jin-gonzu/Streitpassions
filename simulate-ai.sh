#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPORT_DIR="$ROOT/app/build/reports/ai-vs-ai"
mkdir -p "$REPORT_DIR"
rm -f "$REPORT_DIR/summary.txt" "$REPORT_DIR/results.txt" "$REPORT_DIR"/failure-*.txt "$REPORT_DIR"/draw-*.txt "$REPORT_DIR"/limit-*.txt

export AI_SIM_GAMES="${AI_SIM_GAMES:-10}"
export AI_SIM_SEED="${AI_SIM_SEED:-1}"
export AI_SIM_P0="${AI_SIM_P0:-HARD}"
export AI_SIM_P1="${AI_SIM_P1:-HARD}"
export AI_SIM_MAX_ACTIONS="${AI_SIM_MAX_ACTIONS:-150}"
export AI_SIM_MAX_TURN_ACTIONS="${AI_SIM_MAX_TURN_ACTIONS:-150}"
export AI_SIM_STOPP="${AI_SIM_STOPP:-true}"
export AI_SIM_MUST_PLAY="${AI_SIM_MUST_PLAY:-true}"
export AI_SIM_SEQUENCES="${AI_SIM_SEQUENCES:-false}"
export AI_SIM_WASTE_PLAYABLE="${AI_SIM_WASTE_PLAYABLE:-true}"
export AI_SIM_AUTO_REVEAL="${AI_SIM_AUTO_REVEAL:-false}"
export AI_SIM_REPORT_DIR="$(cygpath -w "$REPORT_DIR")"

LOG="$REPORT_DIR/gradle.log"
set +e
(
    cd "$ROOT" || exit 1
    ./gradlew --quiet --no-build-cache cleanTestDebugUnitTest testDebugUnitTest \
        --tests "com.example.streitpatience.AiVsAiSimulationTest"
) >"$LOG" 2>&1
STATUS=$?
set -e

if [[ -f "$REPORT_DIR/summary.txt" ]]; then
    cat "$REPORT_DIR/summary.txt"
else
    echo "Simulation ohne Bericht beendet (Status $STATUS)."
    tail -n 40 "$LOG"
fi
if [[ $STATUS -ne 0 ]]; then
    echo "Gradle-Status $STATUS; volle Ausgabe: $LOG"
fi
exit "$STATUS"
