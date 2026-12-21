"""Заполняет локальную базу из снимка, пересчитывая даты относительно дня запуска."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
from datetime import date, timedelta
from pathlib import Path
from typing import NoReturn

__all__ = (
    "NANO_ID_ALPHABET",
    "load_snapshot",
    "validate_snapshot",
    "local_accounts",
    "project_checkpoints_id",
    "checkpoint_rows",
    "build_sql",
    "build_psql_command",
    "main",
)

SCRIPTS_DIR = Path(__file__).resolve().parent
LOCAL_DEV_DIR = SCRIPTS_DIR.parent
REPO_ROOT = LOCAL_DEV_DIR.parents[1]
DEFAULT_SNAPSHOT_PATH = LOCAL_DEV_DIR / "seed" / "source-data.json"

SOURCE_URL = "https://tpu.community.design/dev/api"
LOCAL_OWNER_USER_ID = 3
EMAIL_DOMAIN = "@local.test"
FIRST_NAME = "Локальный"
USER_BIO_STEM = "Локальный тестовый аккаунт витрины проектов ТПУ"

STUDENT_CODE = "local-student"

STUDENT_USER_ID = 2
STUDENT_PROFILE = {"course_id": 2, "school": "ИШИТР", "study_group": "ЛТ-401"}
STUDENT_COURSE_NAME = "2"
STUDENT_SCHOOL_NAME = "ИШИТР"

# Коды входа должны совпадать с MockAPIClient и OAuth-заглушкой.
_ACCOUNTS = (
    (1, "local-admin", ("Admin", "Mentor"), "Администратор"),
    (2, STUDENT_CODE, ("Default", "Student"), "Студент"),
    (3, "local-mentor", ("Default", "Mentor"), "Ментор"),
    (4, "local-moderator", ("Default", "Moderator"), "Модератор"),
    (5, "local-teacher", ("Default", "Teacher"), "Преподаватель"),
    (6, "local-curator", ("Default", "Curator"), "Куратор"),
    (7, "local-user", ("Default",), "Пользователь"),
    (8, "local-roop", ("Default", "Roop"), "Рооп"),
)

# AdvanceProjectStatusJob закрывает набор в день первого чекпоинта.
_COMPLETED = (-90, -60, -45)
_IN_PROGRESS = (-40, -15, 5)
_UPCOMING = (7, 12, 35)
_CHECKPOINT_IDS = {
    _COMPLETED: "seed_completed_1",
    _IN_PROGRESS: "seed_progress_01",
    _UPCOMING: "seed_upcoming_01",
}
CONTRACT_PROJECTS = {
    "j-9xik6V": ("Study", "InProgress", _IN_PROGRESS),
    "XnOVKCvP": ("Case", "Recruiting", _UPCOMING),
    "y4LZHC84": ("Case", "Pending", _UPCOMING),
    "mIADnl56": ("Case", "Completed", _COMPLETED),
    "GICejsH1": ("Real", "InProgress", _IN_PROGRESS),
    "aVJb9TQK": ("Study", "Recruiting", _UPCOMING),
    "AtR2Wn3l": ("Case", "Recruiting", _UPCOMING),
    "We3JC08b": ("Real", "Completed", _COMPLETED),
}
EXCLUDED_PROJECT_IDS = ("TTDozS0F", "jHlo8v9v", "BZ_20GAU")
PLATFORM_CATEGORIES = ("Repository", "TaskTracker", "OtherPlatforms")

FORBIDDEN_USER_IDS = (283244, 288297)
FORBIDDEN_NAME_RE = re.compile(r"\b(?:Андреев|Егор)\b", re.IGNORECASE)
FORBIDDEN_SECRET_SUBSTRINGS = (
    "eyJ", "bearer ", "token", "cookie", "secret", "password", "passwd",
    "apikey", "@tpu.ru",
)
ISO_DATE_RE = re.compile(r"\d{4}-\d{2}-\d{2}")

# Границы SafeString из ProjectPrdMeta.scala.
PRD_TEXT = {
    "projectGoal": (100, 500), "prerequisites": (200, 600),
    "problemStatement": (100, 1500), "productVision": (100, 500), "businessGoal": (100, 600),
}
PRD_LISTS = {
    "keyFunctionality": (30, 300), "functional": (50, 600), "nonFunctional": (50, 500),
    "businessMetrics": (50, 200), "projectPlan": (100, 400),
}
PRD_KEYS = {
    "Study": ("prerequisites", "projectGoal", "keyFunctionality"),
    "Case": ("prerequisites", "projectGoal", "functional", "problemStatement"),
    "Real": ("productVision", "projectGoal", "businessGoal", "functional",
             "nonFunctional", "businessMetrics", "projectPlan"),
}

_HEADER = (
    "-- Локальный seed витрины проектов ТПУ из infra/local/seed/source-data.json.",
    "-- Даты вычислены при генерации от текущего дня. Стабильные IDs, UPSERT по ключам миграций.",
)


def load_snapshot(path=None):
    path = Path(path) if path is not None else DEFAULT_SNAPSHOT_PATH
    with open(path, encoding="utf-8") as fh:
        return json.load(fh)


def local_accounts():
    accounts = []
    for user_id, code, roles, last_name in _ACCOUNTS:
        account = {
            "user_id": user_id,
            "code": code,
            "roles": list(roles),
            "email": f"{code}{EMAIL_DOMAIN}",
            "first_name": FIRST_NAME,
            "last_name": last_name,
        }
        if code == STUDENT_CODE:
            account["student"] = dict(STUDENT_PROFILE)
        accounts.append(account)
    return accounts


# Порядок символов определяет ID чекпоинтов старого формата.
NANO_ID_ALPHABET = "_-0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"


def project_checkpoints_id(project_id: str) -> str:
    return _CHECKPOINT_IDS[CONTRACT_PROJECTS[project_id][2]]


def _legacy_checkpoints_id(project_id: str) -> str:
    digest = hashlib.sha256(project_id.encode("utf-8")).digest()
    return "".join(
        NANO_ID_ALPHABET[byte % len(NANO_ID_ALPHABET)] for byte in digest[:16]
    )


def checkpoint_rows(data, today):
    rows = {}
    for project in data["projects"]:
        checkpoints_id = project_checkpoints_id(project["id"])
        rows[project["id"]] = [
            (
                checkpoints_id,
                item["title"],
                today + timedelta(days=item["deadlineOffsetDays"]),
            )
            for item in project["checkpoints"]["checkpoints"]
        ]
    return rows


def build_psql_command(compose_project=None):
    command = [
        "docker", "compose", "-f", "infra/local/compose.yml", "exec", "-T",
        "postgres", "psql", "-U", "docker", "-d", "mydb", "-v", "ON_ERROR_STOP=1",
    ]
    if compose_project:
        command = command[:4] + ["--project-name", str(compose_project)] + command[4:]
    return command


def _fail(message: str) -> NoReturn:
    raise ValueError(message)


def validate_snapshot(data) -> None:
    if not isinstance(data, dict):
        _fail("snapshot: корень должен быть JSON-объектом")
    if data.get("sourceUrl") != SOURCE_URL:
        _fail(f"snapshot: sourceUrl должен быть {SOURCE_URL!r}")
    catalogs = data.get("catalogs")
    projects = data.get("projects")
    if not isinstance(catalogs, dict):
        _fail("snapshot: отсутствует catalogs")
    if not isinstance(projects, list):
        _fail("snapshot: отсутствует projects")

    lowered = json.dumps(data, ensure_ascii=False).lower()
    if ISO_DATE_RE.search(lowered):
        _fail("snapshot: найдена абсолютная дата YYYY-MM-DD — допустимы только offsets")
    for needle in FORBIDDEN_SECRET_SUBSTRINGS:
        if needle.lower() in lowered:
            _fail(f"snapshot: найден запрещённый фрагмент {needle!r}")
    if FORBIDDEN_NAME_RE.search(lowered):
        _fail("snapshot: найдено имя реального профиля")
    if any(str(uid) in lowered for uid in FORBIDDEN_USER_IDS):
        _fail("snapshot: найден production user id")
    if "\\u0000" in lowered:
        _fail("snapshot: недопустимый нулевой байт")

    catalog_ids = _validate_catalogs(catalogs)
    _validate_projects(projects, catalog_ids)


def _objects(value, path: str) -> list:
    if not isinstance(value, list) or not all(isinstance(item, dict) for item in value):
        _fail(f"{path}: ожидается список объектов")
    return value


def _nano_id(value, path: str, length=16) -> str:
    if not isinstance(value, str) or len(value) != length or any(c not in NANO_ID_ALPHABET for c in value):
        _fail(f"{path}: неверный NanoId[{length}]")
    return value


def _text(value, path: str, minimum: int, maximum: int) -> str:
    text = _string_or_fail(value, f"{path}: ожидается непустая строка")
    # Scala String.length считает кодовые единицы UTF-16.
    if not minimum <= len(text.encode("utf-16-le")) // 2 <= maximum:
        _fail(f"{path}: ожидается длина от {minimum} до {maximum}")
    return text


def _int32(value) -> bool:
    return type(value) is int and -(2**31) <= value < 2**31


def _string_or_fail(value, message: str) -> str:
    if not isinstance(value, str) or not value.strip():
        _fail(message)
    return value


def _validate_catalogs(catalogs) -> dict:
    for key in ("tags", "tagGroups", "platforms", "roleTypes", "skills", "partners"):
        _objects(catalogs.get(key), f"catalogs.{key}")

    tag_groups = catalogs["tagGroups"]
    if len(tag_groups) != 1:
        _fail(f"catalogs.tagGroups: должен содержать ровно 1 группу, а не {len(tag_groups)}")
    group_ids = set()
    for group in tag_groups:
        gid = _nano_id(group.get("groupId"), "tagGroups.groupId")
        _text(group.get("groupName"), "tagGroups.groupName", 1, 64)
        if gid in group_ids:
            _fail(f"tagGroups: дубликат groupId {gid!r}")
        group_ids.add(gid)

    tags_groups = catalogs["tags"]
    if len(tags_groups) != 1 or len(_objects(tags_groups[0].get("tags"), "tags")) != 7:
        _fail("catalogs.tags: должна быть 1 группа с ровно 7 тегами")
    tag_ids = set()
    for tag in tags_groups[0]["tags"]:
        tid = _nano_id(tag.get("tagId"), "tags.tagId")
        _text(tag.get("tagName"), f"tags {tid}.tagName", 1, 64)
        if _nano_id(tag.get("groupId"), "tags.groupId") not in group_ids:
            _fail(f"tags {tid}: groupId вне tagGroups")
        if tid in tag_ids:
            _fail(f"tags: дубликат tagId {tid!r}")
        tag_ids.add(tid)

    platform_groups = catalogs["platforms"]
    platforms = [
        p for group in platform_groups for p in _objects(group.get("platforms"), "platforms")
    ]
    if len(platform_groups) != 3 or len(platforms) != 6:
        _fail("catalogs.platforms: должно быть 3 категории с 6 платформами суммарно")
    platform_categories = {}
    for platform in platforms:
        pid = _nano_id(platform.get("platformId"), "platforms.platformId")
        _text(platform.get("name"), f"platforms {pid}.name", 1, 64)
        if platform.get("category") not in PLATFORM_CATEGORIES:
            _fail(f"platforms {pid}: неизвестная категория {platform.get('category')!r}")
        if pid in platform_categories:
            _fail(f"platforms: дубликат platformId {pid!r}")
        platform_categories[pid] = platform["category"]
    if set(platform_categories.values()) != set(PLATFORM_CATEGORIES):
        _fail("catalogs.platforms: отсутствует категория")

    role_types = catalogs["roleTypes"]
    if len(role_types) != 7:
        _fail(f"catalogs.roleTypes: должно быть 7 типов ролей, а не {len(role_types)}")
    role_type_ids = set()
    for role_type in role_types:
        rtid = _nano_id(role_type.get("id"), "roleTypes.id")
        _text(role_type.get("name"), f"roleTypes {rtid}.name", 2, 64)
        if rtid in role_type_ids:
            _fail(f"roleTypes: дубликат id {rtid!r}")
        role_type_ids.add(rtid)

    skills = catalogs["skills"]
    if len(skills) != 55:
        _fail(f"catalogs.skills: должно быть 55 навыков, а не {len(skills)}")
    skill_roles = {}
    for skill in skills:
        sid = _nano_id(skill.get("skillId"), "skills.skillId")
        _text(skill.get("skillName"), f"skills {sid}.skillName", 1, 127)
        if _nano_id(skill.get("roleTypeId"), "skills.roleTypeId") not in role_type_ids:
            _fail(f"skills {sid}: roleTypeId вне roleTypes")
        if sid in skill_roles:
            _fail(f"skills: дубликат skillId {sid!r}")
        skill_roles[sid] = skill["roleTypeId"]

    partners = catalogs["partners"]
    if len(partners) != 3:
        _fail(f"catalogs.partners: должно быть 3 партнёра, а не {len(partners)}")
    partner_ids = set()
    for partner in partners:
        pid = _nano_id(partner.get("id"), "partners.id", 8)
        _text(partner.get("name"), f"partners {pid}.name", 1, 127)
        if partner.get("profilePicture") is not None:
            _validate_url(partner["profilePicture"], f"partners {pid}.profilePicture")
        if pid in partner_ids:
            _fail(f"partners: дубликат id {pid!r}")
        partner_ids.add(pid)

    # Дополнительные UNIQUE-ключи таблиц не входят в целевые поля ON CONFLICT.
    for label, entries in (
        ("tags.tagName", [tag["tagName"] for tag in tags_groups[0]["tags"]]),
        ("roleTypes.name", [role["name"] for role in role_types]),
        ("platforms.name/category", [(p["name"], p["category"]) for p in platforms]),
    ):
        if len(set(entries)) != len(entries):
            _fail(f"catalogs.{label}: дубликат")

    return {
        "tagGroups": group_ids,
        "tags": tag_ids,
        "platforms": platform_categories,
        "roleTypes": role_type_ids,
        "skills": skill_roles,
        "partners": partner_ids,
    }


def _validate_projects(projects, catalog_ids: dict) -> None:
    if len(projects) != 8:
        _fail(f"projects: должно быть ровно 8 проектов, а не {len(projects)}")
    seen_ids = set()
    seen_roles = set()
    period_titles = {}
    for project in projects:
        if not isinstance(project, dict):
            _fail("projects: элемент должен быть JSON-объектом")
        pid = _string_or_fail(project.get("id"), "projects: пустой id")
        if pid in EXCLUDED_PROJECT_IDS:
            _fail(f"projects {pid}: мусорные/дублирующие проекты excluded из snapshot")
        expected = CONTRACT_PROJECTS.get(pid)
        if expected is None:
            _fail(f"projects {pid}: id вне контракта (неизвестный или исключённый проект)")
        if pid in seen_ids:
            _fail(f"projects: дубликат id {pid!r}")
        seen_ids.add(pid)

        project_type, status, offsets = expected
        if project.get("type") != project_type:
            _fail(f"projects {pid}: type должен быть {project_type!r}")
        if project.get("status") != status:
            _fail(f"projects {pid}: status должен быть {status!r}")
        if project.get("checkpointOffsets") != list(offsets):
            _fail(f"projects {pid}: checkpointOffsets должен быть {list(offsets)!r}")
        if project.get("ownerId") != LOCAL_OWNER_USER_ID:
            _fail(f"projects {pid}: ownerId должен быть локальным ментором {LOCAL_OWNER_USER_ID}")
        if project.get("isLikedByMe") is not False:
            _fail(f"projects {pid}: isLikedByMe должен быть false")
        if project.get("isPromoted") is not False:
            _fail(f"projects {pid}: isPromoted должен быть false")

        meta = project.get("meta")
        if not isinstance(meta, dict):
            _fail(f"projects {pid}: отсутствует meta")
        _text(meta.get("title"), f"projects {pid}.title", 35, 100)
        _text(meta.get("description"), f"projects {pid}.description", 100, 500)

        partner = project.get("partner")
        if not isinstance(partner, dict):
            _fail(f"projects {pid}: отсутствует partner")
        partner_id = _string_or_fail(
            partner.get("projectPartnerId"), f"projects {pid}: пустой projectPartnerId"
        )
        if partner_id not in catalog_ids["partners"]:
            _fail(f"projects {pid}: partner {partner_id!r} вне catalogs.partners")
        _string_or_fail(partner.get("name"), f"projects {pid}: имя партнёра пустое")

        roles = project.get("roles")
        if not isinstance(roles, list) or not roles:
            _fail(f"projects {pid}: ролей нет")
        for role in roles:
            _validate_role(pid, role, catalog_ids)
            if role["roleId"] in seen_roles:
                _fail(f"projects {pid}: дубликат roleId")
            seen_roles.add(role["roleId"])

        checkpoints = project.get("checkpoints")
        if not isinstance(checkpoints, dict):
            _fail(f"projects {pid}: отсутствует checkpoints")
        group_id = project_checkpoints_id(pid)
        if checkpoints.get("id") != group_id:
            _fail(f"projects {pid}: checkpoints.id должен быть {group_id!r}")
        items = _objects(checkpoints.get("checkpoints"), f"projects {pid}.checkpoints")
        if len(items) != len(offsets):
            _fail(f"projects {pid}: число чекпоинтов не совпадает с offsets")
        titles = [_text(item.get("title"), f"projects {pid}.checkpoints.title", 1, 255) for item in items]
        if len(set(titles)) != len(titles):
            _fail(f"projects {pid}: дубликат title чекпоинта")
        if period_titles.setdefault(group_id, titles) != titles:
            _fail(f"projects {pid}: разные названия чекпоинтов одного периода {group_id}")
        item_offsets = [item.get("deadlineOffsetDays") for item in items]
        if item_offsets != list(offsets) or not all(_int32(n) for n in item_offsets):
            _fail(f"projects {pid}: offsets чекпоинтов не совпадают с контрактом")
        if project.get("customCheckpoints") != []:
            _fail(f"projects {pid}: customCheckpoints должны быть пусты")

        _validate_prd(pid, project)
        _validate_links(pid, project, catalog_ids)


def _validate_role(pid: str, role, catalog_ids: dict) -> None:
    if not isinstance(role, dict):
        _fail(f"projects {pid}: роль должна быть объектом")
    role_id = _nano_id(role.get("roleId"), f"projects {pid}.roleId")
    places, minimum = role.get("placesCount"), role.get("minPlacesCount")
    if not (_int32(places) and _int32(minimum) and 0 <= minimum <= places):
        _fail(f"projects {pid}/{role_id}: требуется 0 <= minPlacesCount <= placesCount")
    role_type = role.get("roleType")
    if not isinstance(role_type, dict):
        _fail(f"projects {pid}/{role_id}: отсутствует roleType")
    role_type_id = _string_or_fail(role_type.get("id"), f"projects {pid}/{role_id}: пустой roleType.id")
    if role_type_id not in catalog_ids["roleTypes"]:
        _fail(f"projects {pid}/{role_id}: roleType вне catalogs.roleTypes")
    if role.get("places") != [] or role.get("placeUserIds") != []:
        _fail(
            f"projects {pid}/{role_id}: места команды должны быть пусты "
            "(снимок без реальных пользователей)"
        )
    if role.get("isAppliedByMe") is not None:
        _fail(f"projects {pid}/{role_id}: isAppliedByMe должен быть null")
    for skill in _objects(role.get("skills"), f"projects {pid}/{role_id}.skills"):
        skill_id = _nano_id(skill.get("skillId"), f"projects {pid}/{role_id}.skillId")
        if catalog_ids["skills"].get(skill_id) != role_type_id:
            _fail(f"projects {pid}/{role_id}: навык не найден для данного типа роли")


def _validate_prd(pid: str, project) -> None:
    prd = project.get("prdMeta")
    if not isinstance(prd, dict):
        _fail(f"projects {pid}: отсутствует prdMeta")
    for key in PRD_KEYS[project["type"]]:
        value = prd.get(key)
        path = f"projects {pid}.prdMeta.{key}"
        if key in PRD_TEXT:
            _text(value, path, *PRD_TEXT[key])
        else:
            if not isinstance(value, list) or (key == "keyFunctionality" and len(value) > 6):
                _fail(f"{path}: недопустимый список")
            for item in value:
                _text(item, path, *PRD_LISTS[key])
    if project["type"] == "Study":
        if prd.get("audience"):
            _fail(f"projects {pid}: поле audience недопустимо для Study")
        return
    audience = _objects(prd.get("audience"), f"projects {pid}.prdMeta.audience")
    if not 1 <= len(audience) <= 3:
        _fail(f"projects {pid}: требуется от 1 до 3 сегментов аудитории")
    for segment in audience:
        _text(segment.get("title"), f"projects {pid}.audience.title", 1, 70)
        _text(segment.get("description"), f"projects {pid}.audience.description", 100, 200)
        for key in ("minAge", "maxAge"):
            if segment.get(key) is not None and not _int32(segment[key]):
                _fail(f"projects {pid}.audience.{key}: ожидается целое число или null")


def _validate_url(value, path: str) -> None:
    url = _text(value, path, 8, 2047)
    if not re.fullmatch(r"https?://[^/\s]+\.[^/\s]+\S*", url):
        _fail(f"{path}: ожидается HTTP(S) URL")


def _validate_links(pid: str, project, catalog_ids: dict) -> None:
    tag_ids = catalog_ids["tags"]
    for category in PLATFORM_CATEGORIES:
        group = category[0].lower() + category[1:]
        links = _objects(project.get(group), f"projects {pid}.{group}")
        if not links and group != "otherPlatforms":
            _fail(f"projects {pid}: пустой {group}")
        seen = set()
        for link in links:
            platform_id = _nano_id(link.get("platformId"), f"projects {pid}/{group}.platformId")
            if catalog_ids["platforms"].get(platform_id) != category or platform_id in seen:
                _fail(f"projects {pid}/{group}: дубликат или неверный platformId")
            seen.add(platform_id)
            _validate_url(link.get("url"), f"projects {pid}/{group}.url")
    primary = project.get("primaryTag")
    if not isinstance(primary, dict) or _nano_id(primary.get("tagId"), "primaryTag.tagId") not in tag_ids:
        _fail(f"projects {pid}: primaryTag вне catalogs.tags")
    for tag in _objects(project.get("tags"), f"projects {pid}.tags"):
        tag_id = _nano_id(tag.get("tagId"), f"projects {pid}.tags.tagId")
        if tag_id not in tag_ids or tag_id == primary["tagId"]:
            _fail(f"projects {pid}: тег вне catalogs.tags или совпадает с primaryTag")


def _q(value) -> str:
    return "'" + str(value).replace("'", "''") + "'"


def _arr(values) -> str:
    if not values:
        return "'{}'::text[]"
    return "ARRAY[" + ", ".join(_q(item) for item in values) + "]::text[]"


def _num(value) -> str:
    return "NULL" if value is None else str(int(value))


def _bool(value) -> str:
    return "TRUE" if value else "FALSE"


def _timestamp_literal(today) -> str:
    return _q(f"{today.isoformat()} 12:00:00+00") + "::timestamptz"


def _dup_free(values):
    seen = set()
    ordered = []
    for value in values:
        if value not in seen:
            seen.add(value)
            ordered.append(value)
    return ordered


def _upsert_tail(table: str, target: str, assignments: str) -> str:
    return f"ON CONFLICT ({target}) DO UPDATE SET\n{assignments}"


def _content_upsert(table, keys, columns, rows, affected="SELECT project_id FROM changed"):
    fields = ", ".join(keys + columns)
    target = ", ".join(keys)
    # У таблиц связей есть только ключи, поэтому RETURNING выдаёт лишь новые связи.
    assignments = ", ".join(f"{col} = EXCLUDED.{col}" for col in columns or keys[:1])
    ids = ", ".join(_q(pid) for pid in CONTRACT_PROJECTS)
    return f"""WITH changed AS (
    INSERT INTO {table} ({fields})
    VALUES {rows}
    ON CONFLICT ({target}) DO UPDATE SET {assignments}
    WHERE ROW({table}.*) IS DISTINCT FROM ROW(EXCLUDED.*)
    RETURNING *
)
UPDATE projects SET vectors_outdated = TRUE
WHERE NOT vectors_outdated AND project_id IN ({ids})
  AND project_id IN ({affected})"""


def _check_seed_ownership(projects) -> str:
    # Внутри $guard$ допустимы только константы и проверенные NanoId.
    accounts = ", ".join(f"({uid}, {_q(code + EMAIL_DOMAIN)})" for uid, code, _, _ in _ACCOUNTS)
    project_ids = ", ".join(_q(pid) for pid in CONTRACT_PROJECTS)
    roles = ", ".join(
        f"({_q(role['roleId'])}, {_q(project['id'])})"
        for project in projects for role in project["roles"]
    )
    return f"""DO $guard$
BEGIN
    IF EXISTS (
        SELECT FROM users u JOIN (VALUES {accounts}) AS seed(user_id, email) USING (user_id)
        WHERE u.email <> seed.email
    ) THEN
        RAISE EXCEPTION 'seed: user ID belongs to another account';
    END IF;
    IF EXISTS (
        SELECT FROM projects WHERE project_id IN ({project_ids}) AND owner_id <> {LOCAL_OWNER_USER_ID}
    ) THEN
        RAISE EXCEPTION 'seed: project ID belongs to another owner';
    END IF;
    IF EXISTS (
        SELECT FROM project_roles r JOIN (VALUES {roles}) AS seed(role_id, project_id) USING (role_id)
        WHERE r.project_id <> seed.project_id
    ) THEN
        RAISE EXCEPTION 'seed: role ID belongs to another project';
    END IF;
END;
$guard$"""


def _build_statements(data, today):
    projects = data["projects"]
    catalogs = data["catalogs"]
    statements = [
        "SET TRANSACTION ISOLATION LEVEL REPEATABLE READ",
        "LOCK TABLE checkpoints, checkpoint_items IN SHARE ROW EXCLUSIVE MODE",
        _check_seed_ownership(projects),
    ]

    for user_id, code, roles, last_name in _ACCOUNTS:
        email = f"{code}{EMAIL_DOMAIN}"
        bio = f"{USER_BIO_STEM}: {last_name.lower()}."
        statements.append(
            "INSERT INTO users (user_id, email, first_name, last_name, bio)\n"
            f"VALUES ({user_id}, {_q(email)}, {_q(FIRST_NAME)}, {_q(last_name)}, {_q(bio)})\n"
            + _upsert_tail(
                "users",
                "user_id",
                "    first_name = EXCLUDED.first_name,\n"
                "    last_name = EXCLUDED.last_name,\n"
                "    bio = COALESCE(NULLIF(users.bio, ''), EXCLUDED.bio),\n"
                "    vectors_outdated = users.vectors_outdated OR users.bio = '' OR\n"
                "        (users.first_name, users.last_name) IS DISTINCT FROM\n"
                "        (EXCLUDED.first_name, EXCLUDED.last_name)",
            )
        )

    role_pairs = ", ".join(
        f"({user_id}, {_q(role)})"
        for user_id, _code, roles, _last in _ACCOUNTS
        for role in roles
    )
    statements.append(
        "INSERT INTO user_roles (user_id, role_id)\n"
        "SELECT account.user_id, catalog.role_id\n"
        "FROM user_roles_catalog catalog\n"
        f"JOIN (VALUES {role_pairs}) AS account(user_id, role_name)\n"
        "    ON account.role_name = catalog.role_name\n"
        + _upsert_tail("user_roles", "user_id, role_id", "    user_id = EXCLUDED.user_id")
    )

    statements.append(
        "INSERT INTO user_student_details (user_id, course_id, study_group)\n"
        f"SELECT {STUDENT_USER_ID}, course.course_id, {_q(STUDENT_PROFILE['study_group'])}\n"
        "FROM courses_catalog course\n"
        f"WHERE course.course_name = {_q(STUDENT_COURSE_NAME)}\n"
        + _upsert_tail(
            "user_student_details",
            "user_id",
            "    course_id = EXCLUDED.course_id,\n"
            "    study_group = EXCLUDED.study_group",
        )
    )

    statements.append(
        "INSERT INTO user_roles_schools (user_id, role_id, school_id)\n"
        f"SELECT {STUDENT_USER_ID}, role_catalog.role_id, school.school_id\n"
        "FROM user_roles_catalog role_catalog\n"
        "CROSS JOIN schools_catalog school\n"
        f"WHERE role_catalog.role_name = 'Student'\n"
        f"  AND school.school_name = {_q(STUDENT_SCHOOL_NAME)}\n"
        + _upsert_tail(
            "user_roles_schools",
            "user_id, role_id, school_id",
            "    user_id = EXCLUDED.user_id,\n"
            "    role_id = EXCLUDED.role_id,\n"
            "    school_id = EXCLUDED.school_id",
        )
    )

    rows = ", ".join(
        f"({_q(group['groupId'])}, {_q(group['groupName'])})" for group in catalogs["tagGroups"]
    )
    statements.append(
        "INSERT INTO tag_groups (group_id, group_name)\n"
        f"VALUES {rows}\n"
        + _upsert_tail("tag_groups", "group_id", "    group_name = EXCLUDED.group_name")
    )

    rows = ", ".join(
        f"({_q(tag['tagId'])}, {_q(tag['tagName'])}, {_q(tag['groupId'])})"
        for group in catalogs["tags"]
        for tag in group["tags"]
    )
    statements.append(_content_upsert(
        "tags", ("tag_id",),
        ("tag_name", "group_id"),
        rows,
        "SELECT project_id FROM changed JOIN project_tags USING (tag_id) "
        "UNION SELECT p.project_id FROM changed c JOIN projects p ON p.primary_tag_id = c.tag_id",
    ))

    rows = ", ".join(
        f"({_q(role_type['id'])}, {_q(role_type['name'])})" for role_type in catalogs["roleTypes"]
    )
    statements.append(_content_upsert(
        "project_role_types_catalog", ("role_type_id",),
        ("name",),
        rows,
        "SELECT project_id FROM changed JOIN project_roles USING (role_type_id)",
    ))

    rows = ", ".join(
        f"({_q(skill['skillId'])}, {_q(skill['skillName'])}, {_q(skill['roleTypeId'])})"
        for skill in catalogs["skills"]
    )
    statements.append(_content_upsert(
        "skills", ("skill_id",),
        ("skill_name", "role_type_id"),
        rows,
        "SELECT project_id FROM changed JOIN project_role_skills USING (skill_id) "
        "JOIN project_roles USING (role_id)",
    ))

    rows = ", ".join(
        f"({_q(platform['platformId'])}, {_q(platform['name'])}, {_q(platform['category'])})"
        for group in catalogs["platforms"]
        for platform in group["platforms"]
    )
    statements.append(
        "INSERT INTO platforms (platform_id, name, category)\n"
        f"VALUES {rows}\n"
        + _upsert_tail(
            "platforms",
            "platform_id",
            "    name = EXCLUDED.name,\n    category = EXCLUDED.category",
        )
    )

    rows = ", ".join(
        f"({_q(partner['id'])}, {_q(partner['name'])}, "
        f"{_q(partner['profilePicture']) if partner.get('profilePicture') else 'NULL'})"
        for partner in catalogs["partners"]
    )
    statements.append(
        "INSERT INTO project_partners (partner_id, name, profile_picture_link)\n"
        f"VALUES {rows}\n"
        + _upsert_tail(
            "project_partners",
            "partner_id",
            "    name = EXCLUDED.name,\n"
            "    profile_picture_link = EXCLUDED.profile_picture_link",
        )
    )

    # До перехода на общие периоды у каждого проекта был свой набор чекпоинтов.
    legacy = ", ".join(
        f"({_q(pid)}, {_q(_legacy_checkpoints_id(pid))})" for pid in CONTRACT_PROJECTS
    )
    statements.append(f"""CREATE TEMP TABLE seed_old_checkpoints ON COMMIT DROP AS
SELECT p.checkpoint_id FROM projects p
JOIN (VALUES {legacy}) AS old(project_id, checkpoint_id) USING (project_id, checkpoint_id)""")

    group_ids = ", ".join(_q(gid) for gid in _CHECKPOINT_IDS.values())
    project_ids = ", ".join(_q(pid) for pid in CONTRACT_PROJECTS)
    statements.append(f"""DO $guard$
BEGIN
    IF EXISTS (
        SELECT FROM checkpoints c LEFT JOIN projects p ON p.checkpoint_id = c.checkpoints_id
        WHERE c.checkpoints_id IN ({group_ids})
          AND (p.project_id IS NULL OR p.project_id NOT IN ({project_ids}))
    ) THEN
        RAISE EXCEPTION 'seed: checkpoint group is not exclusive to seed projects';
    END IF;
END;
$guard$""")
    rows = ", ".join(f"({_q(gid)})" for gid in _CHECKPOINT_IDS.values())
    statements.append(
        f"INSERT INTO checkpoints (checkpoints_id) VALUES {rows} ON CONFLICT DO NOTHING"
    )
    cp_rows = checkpoint_rows(data, today)
    groups = {project_checkpoints_id(pid): items for pid, items in cp_rows.items()}
    for group_id, items in groups.items():
        titles = ", ".join(_q(title) for _, title, _ in items)
        statements.append(
            f"DELETE FROM checkpoint_items WHERE checkpoints_id = {_q(group_id)} "
            f"AND title NOT IN ({titles})"
        )
        rows = ", ".join(
            f"({_q(checkpoints_id)}, {_q(title)}, {_q(deadline.isoformat())})"
            for checkpoints_id, title, deadline in items
        )
        statements.append(
            "INSERT INTO checkpoint_items (checkpoints_id, title, deadline)\n"
            f"VALUES {rows}\n"
            + _upsert_tail(
                "checkpoint_items", "checkpoints_id, title",
                "    deadline = EXCLUDED.deadline",
            )
        )

    for project in projects:
        pid = project["id"]
        meta = project["meta"]
        created = min(today, cp_rows[pid][0][2] - timedelta(days=1))
        statements.append(
            "INSERT INTO projects (project_id, title, description, type_id, status_id, "
            "checkpoint_id, owner_id, real_partner_id, user_partner_id, primary_tag_id, "
            "is_promoted, created_at)\n"
            f"SELECT {_q(pid)}, {_q(meta['title'])}, {_q(meta['description'])}, "
            f"pt.type_id, ps.status_id, {_q(project_checkpoints_id(pid))}, "
            f"{LOCAL_OWNER_USER_ID}, {_q(project['partner']['projectPartnerId'])}, NULL, "
            f"{_q(project['primaryTag']['tagId'])}, {_bool(project['isPromoted'])}, "
            f"{_timestamp_literal(created)}\n"
            "FROM project_types_catalog pt\n"
            "CROSS JOIN project_statuses_catalog ps\n"
            f"WHERE pt.type_name = {_q(project['type'])}\n"
            f"  AND ps.status_name = {_q(project['status'])}\n"
            + _upsert_tail(
                "projects",
                "project_id",
                "    created_at = EXCLUDED.created_at,\n"
                "    title = EXCLUDED.title,\n"
                "    description = EXCLUDED.description,\n"
                "    type_id = EXCLUDED.type_id,\n"
                "    status_id = EXCLUDED.status_id,\n"
                "    checkpoint_id = EXCLUDED.checkpoint_id,\n"
                "    owner_id = EXCLUDED.owner_id,\n"
                "    real_partner_id = EXCLUDED.real_partner_id,\n"
                "    user_partner_id = EXCLUDED.user_partner_id,\n"
                "    primary_tag_id = EXCLUDED.primary_tag_id,\n"
                "    is_promoted = EXCLUDED.is_promoted,\n"
                "    vectors_outdated = projects.vectors_outdated OR\n"
                "        (projects.title, projects.description, projects.primary_tag_id) IS DISTINCT FROM\n"
                "        (EXCLUDED.title, EXCLUDED.description, EXCLUDED.primary_tag_id)",
            )
        )

    statements.append("""DELETE FROM checkpoints c USING seed_old_checkpoints old
WHERE c.checkpoints_id = old.checkpoint_id
  AND NOT EXISTS (SELECT FROM projects WHERE checkpoint_id = c.checkpoints_id)""")
    # Как в CheckpointDoobie, обе границы периода включены.
    statements.append(f"""DO $guard$
BEGIN
    IF EXISTS (
        WITH periods AS (
            SELECT checkpoints_id, daterange(MIN(deadline), MAX(deadline), '[]') AS span
            FROM checkpoint_items GROUP BY checkpoints_id
        )
        SELECT FROM periods a JOIN periods b ON a.checkpoints_id <> b.checkpoints_id
        WHERE a.checkpoints_id IN ({group_ids}) AND a.span && b.span
    ) THEN
        RAISE EXCEPTION 'seed: checkpoint periods overlap';
    END IF;
END;
$guard$""")

    for project in projects:
        pid = project["id"]
        prd = project["prdMeta"]
        if project["type"] == "Study":
            statements.append(_content_upsert(
                "study_project_details", ("project_id",),
                ("prerequisites", "project_goal", "key_functionality"),
                f"({_q(pid)}, {_q(prd['prerequisites'])}, {_q(prd['projectGoal'])}, "
                f"{_arr(prd['keyFunctionality'])})",
            ))
        elif project["type"] == "Case":
            statements.append(_content_upsert(
                "case_project_details", ("project_id",),
                ("prerequisites", "project_goal", "functional", "problem_statement"),
                f"({_q(pid)}, {_q(prd['prerequisites'])}, {_q(prd['projectGoal'])}, "
                f"{_arr(prd['functional'])}, {_q(prd['problemStatement'])})",
            ))
        else:
            statements.append(_content_upsert(
                "real_project_details", ("project_id",),
                ("product_vision", "project_goal", "business_goal", "functional",
                 "non_functional", "business_metrics", "project_plan"),
                f"({_q(pid)}, {_q(prd['productVision'])}, {_q(prd['projectGoal'])}, "
                f"{_q(prd['businessGoal'])}, {_arr(prd['functional'])}, "
                f"{_arr(prd['nonFunctional'])}, {_arr(prd['businessMetrics'])}, "
                f"{_arr(prd['projectPlan'])})",
            ))

    for project in projects:
        audience = project["prdMeta"].get("audience") or []
        if not audience:
            continue
        rows = ", ".join(
            f"({_q(project['id'])}, {index}, {_q(segment['title'])}, "
            f"{_num(segment.get('minAge'))}, {_num(segment.get('maxAge'))}, "
            f"{_q(segment['description'])})"
            for index, segment in enumerate(audience, start=1)
        )
        statements.append(_content_upsert(
            "project_audiences", ("project_id", "segment_number"),
            ("title", "min_age", "max_age", "description"),
            rows,
        ))

    rows = ", ".join(
        f"({_q(role['roleId'])}, {_q(project['id'])}, {int(role['placesCount'])}, "
        f"{int(role['minPlacesCount'])}, {_q(role['roleType']['id'])})"
        for project in projects
        for role in project["roles"]
    )
    statements.append(_content_upsert(
        "project_roles", ("role_id",),
        ("project_id", "places_count", "min_places_count", "role_type_id"),
        rows,
    ))

    for project in projects:
        for role in project["roles"]:
            skill_ids = _dup_free([skill["skillId"] for skill in role["skills"]])
            if not skill_ids:
                continue
            rows = ", ".join(
                f"({_q(role['roleId'])}, {_q(skill_id)})" for skill_id in skill_ids
            )
            statements.append(_content_upsert(
                "project_role_skills", ("role_id", "skill_id"),
                (),
                rows,
                "SELECT project_id FROM changed JOIN project_roles USING (role_id)",
            ))

    # В старых версиях seed основной тег дублировался в project_tags.
    statements.append(
        "DELETE FROM project_tags t USING projects p\n"
        f"WHERE t.project_id IN ({project_ids})\n"
        "  AND t.project_id = p.project_id AND t.tag_id = p.primary_tag_id"
    )
    for project in projects:
        pid = project["id"]
        tag_ids = _dup_free([tag["tagId"] for tag in project["tags"]])
        if not tag_ids:
            continue
        rows = ", ".join(f"({_q(pid)}, {_q(tag_id)})" for tag_id in tag_ids)
        statements.append(_content_upsert(
            "project_tags", ("project_id", "tag_id"),
            (),
            rows,
        ))

    for project in projects:
        pid = project["id"]
        links = [
            (link["platformId"], link["url"])
            for group in ("repository", "taskTracker", "otherPlatforms")
            for link in project[group]
        ]
        links = _dup_free(links)
        if not links:
            continue
        rows = ", ".join(f"({_q(pid)}, {_q(platform_id)}, {_q(url)})" for platform_id, url in links)
        statements.append(
            "INSERT INTO project_platform_links (project_id, platform_id, url)\n"
            f"VALUES {rows}\n"
            + _upsert_tail(
                "project_platform_links", "project_id, platform_id",
                "    url = EXCLUDED.url",
            )
        )

    return statements


def build_sql(data, today) -> str:
    validate_snapshot(data)
    lines = [f"{line}\n" for line in _HEADER]
    lines.append("BEGIN;\n")
    for statement in _build_statements(data, today):
        lines.append(f"{statement};\n\n")
    lines.append("COMMIT;\n")
    return "".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(
        allow_abbrev=False,
        description=(
            "Засеивает данные витрины проектов ТПУ из infra/local/seed/source-data.json "
            "одной транзакцией через docker compose exec psql."
        )
    )
    parser.add_argument(
        "--compose-project",
        default=None,
        help="имя Docker Compose-проекта (добавляет --project-name к команде compose)",
    )
    parser.add_argument(
        "--snapshot",
        default=None,
        help="путь к source-data.json (по умолчанию infra/local/seed/source-data.json)",
    )
    args = parser.parse_args(argv)
    if args.compose_project is not None and not re.fullmatch(r"[a-z0-9][a-z0-9_-]*", args.compose_project):
        parser.error("некорректное имя Compose-проекта")

    try:
        data = load_snapshot(args.snapshot)
        today = date.today()
        sql = build_sql(data, today)
    except (OSError, ValueError) as exc:
        print(f"seed: snapshot не принят: {exc}", file=sys.stderr)
        return 2

    statement_count = sql.count("INSERT INTO")
    command = build_psql_command(args.compose_project)
    print(
        f"seed: {len(local_accounts())} аккаунтов, {len(data['projects'])} проектов, "
        f"{statement_count} upsert-вставок, today={today.isoformat()}, "
        f"одна транзакция ON_ERROR_STOP."
    )
    try:
        subprocess.run(
            command,
            input=sql,
            text=True,
            encoding="utf-8",
            cwd=str(REPO_ROOT),
            check=True,
        )
    except FileNotFoundError:
        print("seed: docker/cli не найден в PATH", file=sys.stderr)
        return 1
    except subprocess.CalledProcessError as exc:
        print(f"seed: psql завершился с кодом {exc.returncode}; откат транзакции", file=sys.stderr)
        return exc.returncode or 1
    print("seed: транзакция применена.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
