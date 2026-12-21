#!/usr/bin/env python3
"""Smoke-проверка локального fullstack-стека (infra/local/compose.yml)."""

from __future__ import annotations

import argparse
import json
import math
import os
import sys
import time
import urllib.error
import urllib.request

from seed import CONTRACT_PROJECTS

ENV_FRONTEND = os.environ.get("FRONTEND_URL", "http://localhost:5173")
ENV_BACKEND = os.environ.get("BACKEND_URL", "http://localhost:8080")
ENV_ADMIN = os.environ.get("ADMIN_URL", "http://localhost:5174")

INDEX_MARKERS = ('<div id="root">', "ТПУ | Витрина проектов")
ADMIN_INDEX_MARKERS = ('<div id="root">', "Витрина проектов ТПУ — Панель управления")

EXCERPT_LIMIT = 300
RECRUITING_PROJECT_IDS = {
    pid for pid, (_, status, _) in CONTRACT_PROJECTS.items() if status == "Recruiting"
}


def fetch_json_list(url: str, timeout: float) -> tuple[bool, str]:
    status, body = http_get(url, timeout)
    if status != 200:
        return False, f"HTTP {status}, тело: {excerpt(body)}"
    try:
        data = json.loads(body)
    except json.JSONDecodeError:
        return False, f"ответ не JSON: {excerpt(body)}"
    if not isinstance(data, list):
        return False, f"ожидался JSON-список, получено: {type(data).__name__}"
    return True, f"HTTP 200, JSON-список из {len(data)} элементов"


def fetch_projects(url: str, timeout: float) -> tuple[bool, str]:
    status, body = http_get(url, timeout)
    if status != 200:
        return False, f"HTTP {status}"
    try:
        data = json.loads(body)
    except json.JSONDecodeError:
        return False, "ответ поиска не JSON"
    if not isinstance(data, dict) or type(data.get("total")) is not int or not isinstance(data.get("hits"), list):
        return False, "нет полей total и hits в выдаче поиска"
    if data["total"] < 1 or not data["hits"]:
        return False, "каталог пуст, проверьте seed и синхронизацию с Meilisearch"
    recruiting = {
        hit["id"] for hit in data["hits"]
        if isinstance(hit, dict) and isinstance(hit.get("id"), str) and hit.get("status") == "Recruiting"
    }
    missing = RECRUITING_PROJECT_IDS - recruiting
    if missing:
        return False, f"в выдаче Recruiting нет проектов: {', '.join(sorted(missing))}"
    return True, f"HTTP 200, открыт набор в проекты {', '.join(sorted(RECRUITING_PROJECT_IDS))}"


def fetch_index_html(url: str, timeout: float, markers=INDEX_MARKERS) -> tuple[bool, str]:
    status, body = http_get(url, timeout)
    if status != 200:
        return False, f"HTTP {status}, тело: {excerpt(body)}"
    missing = [marker for marker in markers if marker not in body]
    if missing:
        return False, f"в HTML нет маркеров: {missing}, тело: {excerpt(body)}"
    return True, "HTTP 200, HTML-каркас найден"


def fetch_admin_index_html(url: str, timeout: float) -> tuple[bool, str]:
    return fetch_index_html(url, timeout, ADMIN_INDEX_MARKERS)


def http_get(url: str, timeout: float) -> tuple[int, str]:
    request = urllib.request.Request(url, method="GET")
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.status, response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as error:
        with error:
            return error.code, error.read().decode("utf-8", "replace")


def excerpt(body: str) -> str:
    flat = " ".join(body.split())
    return flat[:EXCERPT_LIMIT] + ("…" if len(flat) > EXCERPT_LIMIT else "")


def check_with_retries(
    name: str, url: str, timeout: float, retries: int, delay: float, probe
) -> bool:
    ok = False
    last_message = "проверка не выполнялась"
    for attempt in range(1, retries + 1):
        try:
            ok, last_message = probe(url, timeout)
        except (urllib.error.URLError, OSError, TimeoutError) as error:
            last_message = f"соединение не установлено: {error.__class__.__name__}"
        if ok:
            print(f"[PASS] {name:<28} {url} -> {last_message}")
            return True
        if attempt < retries:
            time.sleep(delay)
    print(f"[FAIL] {name:<28} {url} -> {last_message}")
    return False


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=(__doc__ or "Smoke-проверка fullstack-стека").splitlines()[0])
    parser.add_argument(
        "--frontend-url",
        default=ENV_FRONTEND,
        help=f"базовый URL frontend'а (env FRONTEND_URL, по умолчанию {ENV_FRONTEND})",
    )
    parser.add_argument(
        "--admin-url",
        default=ENV_ADMIN,
        help=f"базовый URL admin (env ADMIN_URL, по умолчанию {ENV_ADMIN})",
    )
    parser.add_argument(
        "--backend-url",
        default=ENV_BACKEND,
        help=f"базовый URL backend'а (env BACKEND_URL, по умолчанию {ENV_BACKEND})",
    )
    parser.add_argument("--timeout", type=float, default=10.0, help="таймаут одного запроса, сек")
    parser.add_argument("--retries", type=int, help="попыток на проверку (по умолчанию 40, для поиска 150)")
    parser.add_argument("--retry-delay", type=float, default=2.0, help="пауза между попытками, сек")
    args = parser.parse_args()
    if (args.retries is not None and args.retries < 1) or not math.isfinite(args.timeout) or args.timeout <= 0:
        parser.error("--retries и --timeout должны быть положительными")
    if not math.isfinite(args.retry_delay) or args.retry_delay < 0:
        parser.error("--retry-delay должен быть конечным и неотрицательным")
    # Новые проекты могут появиться в поиске только после первого расчёта векторов на CPU.
    args.project_retries = args.retries or 150
    args.retries = args.retries or 40
    return args


def main() -> int:
    args = parse_args()
    print(f"smoke: frontend={args.frontend_url} admin={args.admin_url} backend={args.backend_url}")

    ok = True
    ok &= check_with_retries(
        "backend: GET /api/tags",
        f"{args.backend_url.rstrip('/')}/api/tags",
        args.timeout,
        args.retries,
        args.retry_delay,
        fetch_json_list,
    )
    ok &= check_with_retries(
        "frontend: GET /",
        f"{args.frontend_url.rstrip('/')}/",
        args.timeout,
        args.retries,
        args.retry_delay,
        fetch_index_html,
    )
    ok &= check_with_retries(
        "proxy: GET /api/tags",
        f"{args.frontend_url.rstrip('/')}/api/tags",
        args.timeout,
        args.retries,
        args.retry_delay,
        fetch_json_list,
    )

    ok &= check_with_retries(
        "admin: GET /",
        f"{args.admin_url.rstrip('/')}/",
        args.timeout,
        args.retries,
        args.retry_delay,
        fetch_admin_index_html,
    )
    ok &= check_with_retries(
        "admin proxy: GET /api/tags",
        f"{args.admin_url.rstrip('/')}/api/tags",
        args.timeout,
        args.retries,
        args.retry_delay,
        fetch_json_list,
    )

    ok &= check_with_retries(
        "proxy: GET /api/projects",
        f"{args.frontend_url.rstrip('/')}/api/projects?status=Recruiting&limit=100",
        args.timeout,
        args.project_retries,
        args.retry_delay,
        fetch_projects,
    )
    print("smoke: OK" if ok else "smoke: FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
