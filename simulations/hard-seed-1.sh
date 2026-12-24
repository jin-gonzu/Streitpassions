#!/usr/bin/env bash
set -euo pipefail

# Kontrolllauf: HARD vs HARD, Seed 1, Standardregeln.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export AI_SIM_GAMES="${AI_SIM_GAMES:-1}"
export AI_SIM_SEED="${AI_SIM_SEED:-1}"
export AI_SIM_P0="${AI_SIM_P0:-HARD}"
export AI_SIM_P1="${AI_SIM_P1:-HARD}"
export AI_SIM_SEQUENCES="${AI_SIM_SEQUENCES:-false}"
export AI_SIM_MAX_ACTIONS="${AI_SIM_MAX_ACTIONS:-20000}"
export AI_SIM_MAX_TURN_ACTIONS="${AI_SIM_MAX_TURN_ACTIONS:-400}"

exec "$ROOT/simulate-ai.sh"
