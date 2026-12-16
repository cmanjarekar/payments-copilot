#!/usr/bin/env bash
# Copies the logs of the payments platform into ./logs, where the copilot reads them, until you stop it with Ctrl+C.
# In production a log shipper would do this.
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p logs
for service in payments-platform fraud-engine auth-server; do
    container=$(docker ps -aq --filter "label=com.docker.compose.project=open-banking" \
                              --filter "label=com.docker.compose.service=$service" | head -n 1)
    if [ -z "$container" ]; then
        echo "The payments platform is not running: no $service container" >&2
        exit 1
    fi
    # --follow ends when a container stops, so start again when it is back
    (
        since=24h
        while true; do
            docker logs --follow --since "$since" "$container" >> "logs/$service.log" 2>&1 || true
            since=$(date -u +%Y-%m-%dT%H:%M:%SZ)
            sleep 2
        done
    ) &
done
echo "Collecting logs. Press Ctrl+C to stop."
trap 'kill $(jobs -p) 2>/dev/null' EXIT
wait
