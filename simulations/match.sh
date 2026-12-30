#!/usr/bin/env bash
# Match-Messung: Herausforderer vs Gegner in BEIDEN Sitzen, archiviert.
# Ein Skript fuer Dev-Läufe (konsekutive Seeds) und die finale Pool-Messung.
#
# Beispiele:
#   AI_MATCH_CHALLENGER=EXPERT ./simulations/match.sh
#   AI_MATCH_CHALLENGER=EXPERT AI_MATCH_GAMES=20 ./simulations/match.sh
#   AI_MATCH_CHALLENGER=EXPERT AI_MATCH_SEED_FILE=simulations/benchmark-pool.txt ./simulations/match.sh
#
# Env:
#   AI_MATCH_CHALLENGER     (Pflicht) Difficulty-Name des Herausforderers
#   AI_MATCH_OPPONENT       Default HARD
#   AI_MATCH_SEED_FILE      optional; ohne Datei: AI_MATCH_GAMES (Default 50)
#                           konsekutive Seeds ab AI_MATCH_SEED (Default 1)
#   AI_MATCH_WINDOW         Default 1000 (benoetigt AI_SIM_ALLOW_LONG, setzt das Skript)
#   AI_MATCH_TRIVIAL_BELOW  Default 100: Siege unter dieser Schrittzahl werden
#                           separat als "trivial" ausgewiesen
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHALLENGER="${AI_MATCH_CHALLENGER:?AI_MATCH_CHALLENGER muss gesetzt sein (z.B. EXPERT)}"
OPPONENT="${AI_MATCH_OPPONENT:-HARD}"
WINDOW="${AI_MATCH_WINDOW:-1000}"
TRIVIAL="${AI_MATCH_TRIVIAL_BELOW:-100}"

if [[ -n "${AI_MATCH_SEED_FILE:-}" ]]; then
    case "$AI_MATCH_SEED_FILE" in
        /*) SEED_FILE="$AI_MATCH_SEED_FILE" ;;
        *)  SEED_FILE="$ROOT/$AI_MATCH_SEED_FILE" ;;
    esac
    SEED_ARGS=("AI_SIM_SEED_FILE=$(cygpath -w "$SEED_FILE")")
    LABEL="Seed-Datei $SEED_FILE"
else
    GAMES="${AI_MATCH_GAMES:-50}"
    FIRST="${AI_MATCH_SEED:-1}"
    SEED_ARGS=("AI_SIM_GAMES=$GAMES" "AI_SIM_SEED=$FIRST")
    LABEL="Seeds $FIRST..$((FIRST + GAMES - 1))"
fi

ARCHIVE_ROOT="$ROOT/app/build/reports/ai-vs-ai-benchmark"
TIMESTAMP="$(date +%Y%m%d-%H%M%S)"
ARCHIVE="$ARCHIVE_ROOT/match-$TIMESTAMP"
mkdir -p "$ARCHIVE"

echo "Match: $CHALLENGER vs $OPPONENT, $LABEL, Fenster=$WINDOW, beide Sitze"
echo "Archiv: $ARCHIVE"

run_pass() {
    local name="$1" p0="$2" p1="$3"
    local raw="$ARCHIVE/$name"
    mkdir -p "$raw"
    echo "=== Pass $name: p0=$p0 vs p1=$p1 ==="
    set +e
    (
        cd "$ROOT" || exit 1
        env "${SEED_ARGS[@]}" \
            AI_SIM_P0="$p0" AI_SIM_P1="$p1" \
            AI_SIM_ALLOW_LONG=true \
            AI_SIM_MAX_ACTIONS="$WINDOW" AI_SIM_MAX_TURN_ACTIONS="$WINDOW" \
            AI_SIM_REPORT_DIR="$(cygpath -w "$raw")" \
            ./gradlew --quiet --no-build-cache cleanTestDebugUnitTest testDebugUnitTest \
                --tests "com.example.streitpatience.AiVsAiSimulationTest"
    ) >"$ARCHIVE/$name.log" 2>&1
    local status=$?
    set -e
    if [[ ! -f "$raw/results.txt" ]]; then
        echo "Pass $name ohne Ergebnisse (Gradle-Status $status). Letzte Log-Zeilen:"
        tail -n 30 "$ARCHIVE/$name.log"
        return 1
    fi
    grep -E "^(AI-Simulation|BEENDET)" "$raw/summary.txt"
}

run_pass "challenger-p0" "$CHALLENGER" "$OPPONENT"
run_pass "challenger-p1" "$OPPONENT" "$CHALLENGER"

# Aggregation ueber beide Sitze: Pass 1 = Challenger als p0, Pass 2 = Challenger als p1.
awk -v trivial="$TRIVIAL" -v ch="$CHALLENGER" -v op="$OPPONENT" '
FNR == 1 { pass++ }
{
    ergebnis=""; schritte=0
    for (i = 1; i <= NF; i++) {
        if ($i ~ /^ergebnis=/) ergebnis = substr($i, 10)
        else if ($i ~ /^schritte=/) schritte = substr($i, 10) + 0
    }
    games++
    s += schritte
    if (pass == 1) {
        if (ergebnis == "SIEG_0") { cw++; if (schritte < trivial) ctv++ }
        else if (ergebnis == "SIEG_1") ow++
        else if (ergebnis == "REMIS") dr++
        else other++
    } else {
        if (ergebnis == "SIEG_1") { cw++; if (schritte < trivial) ctv++ }
        else if (ergebnis == "SIEG_0") ow++
        else if (ergebnis == "REMIS") dr++
        else other++
    }
}
END {
    z = 1.96
    p = (games > 0) ? cw / games : 0
    denom = 1 + z * z / games
    center = (p + z * z / (2 * games)) / denom
    margin = z * sqrt(p * (1 - p) / games + z * z / (4 * games * games)) / denom
    printf "MATCH %s vs %s: Partien=%d %s-Siege=%d (%.1f%%, Wilson95 %.1f-%.1f%%) %s-Siege=%d Remis=%d Sonstige=%d triviale Siege(<%d)=%d Ø-Schritte=%.0f\n", \
        ch, op, games, ch, cw, 100 * p, 100 * (center - margin), 100 * (center + margin), \
        op, ow, dr, other, trivial, ctv, (games > 0 ? s / games : 0)
}' "$ARCHIVE/challenger-p0/results.txt" "$ARCHIVE/challenger-p1/results.txt" | tee "$ARCHIVE/match-summary.txt"
