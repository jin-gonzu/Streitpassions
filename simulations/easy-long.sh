#!/usr/bin/env bash
set -euo pipefail

# Erweiterte Diagnose: Standard EASY vs EASY, max. 300 Aktionen.
# Die normale Simulation bleibt ohne AI_SIM_ALLOW_LONG auf 150 Aktionen begrenzt.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export AI_SIM_ALLOW_LONG=true
export AI_SIM_GAMES="${AI_SIM_GAMES:-20}"
export AI_SIM_SEED="${AI_SIM_SEED:-1}"
export AI_SIM_P0="${AI_SIM_P0:-EASY}"
export AI_SIM_P1="${AI_SIM_P1:-EASY}"
export AI_SIM_SEQUENCES="${AI_SIM_SEQUENCES:-false}"
export AI_SIM_MAX_ACTIONS="${AI_SIM_MAX_ACTIONS:-300}"
export AI_SIM_MAX_TURN_ACTIONS="${AI_SIM_MAX_TURN_ACTIONS:-300}"

exec "$ROOT/simulate-ai.sh"
