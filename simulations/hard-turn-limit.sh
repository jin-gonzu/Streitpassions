#!/usr/bin/env bash
set -euo pipefail

# Diagnose mit zusätzlichem Zuglimit 100 innerhalb des 150-Aktionen-Fensters.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export AI_SIM_GAMES="${AI_SIM_GAMES:-1}"
export AI_SIM_SEED="${AI_SIM_SEED:-1}"
export AI_SIM_P0="${AI_SIM_P0:-HARD}"
export AI_SIM_P1="${AI_SIM_P1:-HARD}"
export AI_SIM_SEQUENCES="${AI_SIM_SEQUENCES:-false}"
export AI_SIM_MAX_ACTIONS="${AI_SIM_MAX_ACTIONS:-150}"
export AI_SIM_MAX_TURN_ACTIONS="${AI_SIM_MAX_TURN_ACTIONS:-100}"

exec "$ROOT/simulate-ai.sh"
