#!/usr/bin/env bash
# Unattended driver: re-runs a headless Claude Code orchestrator until docs/orchestration-log.md
# contains the line "UNATTENDED: DONE". Each run resumes from the manifest + log (no chat context).
# Usage-limit / errors: waits and retries. Logs: .unattended/run-<n>.log (gitignored).
# Env: MAX_RUNS (default 200), LIMIT_WAIT (s, default 1800), PAUSE (s, default 60), MODEL (optional).
set -u
cd "$(dirname "$0")/.."
mkdir -p .unattended
MAX_RUNS=${MAX_RUNS:-200}; LIMIT_WAIT=${LIMIT_WAIT:-1800}; PAUSE=${PAUSE:-60}
PROMPT='Modo unattended: sigue CLAUDE.md, seccion "Unattended mode". Retoma desde docs/port-manifest.md y docs/orchestration-log.md (deja en wip->todo cualquier tarea wip sin commit). Avanza tarea a tarea delegando en subagentes. No preguntes: registra dudas en docs/open-questions.md y continua. Al alcanzar la stop condition escribe el resumen final y la linea "UNATTENDED: DONE" al final de docs/orchestration-log.md y haz commit.'
for n in $(seq 1 "$MAX_RUNS"); do
  if grep -q '^UNATTENDED: DONE' docs/orchestration-log.md; then echo "done"; exit 0; fi
  log=".unattended/run-$n.log"
  echo "[$(date '+%F %T')] run $n -> $log"
  claude -p ${MODEL:+--model "$MODEL"} --permission-mode auto "$PROMPT" >"$log" 2>&1
  rc=$?
  if [ $rc -ne 0 ] || grep -qiE 'usage limit|rate limit|limit reached|resets at|overloaded' "$log"; then
    echo "[$(date '+%F %T')] run $n rc=$rc (limit/error), waiting ${LIMIT_WAIT}s"; tail -3 "$log"
    sleep "$LIMIT_WAIT"
  else
    sleep "$PAUSE"
  fi
done
echo "MAX_RUNS reached"; exit 1
