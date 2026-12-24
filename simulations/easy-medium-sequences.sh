#!/usr/bin/env bash
set -euo pipefail

# Loop-Reproduktion: drei Partien ab Seed 11, EASY vs MEDIUM, Folgen-Züge an.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export AI_SIM_GAMES="${AI_SIM_GAMES:-3}"
export AI_SIM_SEED="${AI_SIM_SEED:-11}"
export AI_SIM_P0="${AI_SIM_P0:-EASY}"
export AI_SIM_P1="${AI_SIM_P1:-MEDIUM}"
export AI_SIM_SEQUENCES="${AI_SIM_SEQUENCES:-true}"
export AI_SIM_MAX_ACTIONS="${AI_SIM_MAX_ACTIONS:-5000}"
export AI_SIM_MAX_TURN_ACTIONS="${AI_SIM_MAX_TURN_ACTIONS:-400}"

exec "$ROOT/simulate-ai.sh"
