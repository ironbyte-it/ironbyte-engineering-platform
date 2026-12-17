#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(dirname "$SCRIPT_DIR")"
cd "$REPO_ROOT"

ACTION="${1:-up}"
TARGET="${2:-all}"

profile_args() {
  case "$1" in
    all)          echo "--profile all" ;;
    infra)        echo "--profile infra" ;;
    backend)      echo "--profile backend" ;;
    auth|auth-service) echo "--profile auth" ;;
    frontend)     echo "--profile frontend" ;;
    tools)        echo "--profile all --profile tools" ;;
    *)            echo "--profile all --profile tools" ;;
  esac
}

case "$ACTION" in
  up)
    # shellcheck disable=SC2046
    docker compose $(profile_args "$TARGET") up -d --build
    # shellcheck disable=SC2046
    docker compose $(profile_args "$TARGET") ps
    ;;
  rebuild)
    if [[ "$TARGET" == "all" ]]; then
      docker compose --profile all up -d --build
    else
      SVC="${TARGET/auth/auth-service}"
      # shellcheck disable=SC2046
      docker compose $(profile_args "$TARGET") up -d --no-deps --build "$SVC"
    fi
    ;;
  stop)
    if [[ "$TARGET" == "all" ]]; then
      docker compose --profile all --profile tools down
    else
      docker compose --profile all --profile tools stop "$TARGET"
    fi
    ;;
  down)
    docker compose --profile all --profile tools down
    ;;
  status)
    docker compose --profile all --profile tools ps -a
    ;;
  logs)
    if [[ "$TARGET" == "all" ]]; then
      docker compose --profile all --profile tools logs -f --tail=100
    else
      docker compose --profile all --profile tools logs -f --tail=100 "$TARGET"
    fi
    ;;
  *)
    echo "Usage: $0 {up|rebuild|stop|down|status|logs} [all|infra|backend|auth|frontend|tools|<service>]"
    exit 1
    ;;
esac
