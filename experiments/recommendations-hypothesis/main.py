"""Оценка модели tev1: насколько студент подходит проекту.

Как это работает
----------------
1. Данные. Из tests.json берутся кейсы: профиль студента, projectId и
   правильный ответ expected_score (уровень 0–5). Из projects.json (ответ API
   витрины) строится каталог проектов по id.

2. Текст проекта собирает код, без модели: название и описание (meta), тип,
   партнёр, теги и поля prdMeta (цели, требования, аудитория, план) — как есть,
   без сокращений. Роль считается открытой, если placesCount больше числа
   занявших (places). Занятые роли модель не видит.

3. Текст студента: курс, школа, заявленные навыки и раздел «О себе». Имя,
   контакты, группа и портфолио отбрасываются — навыков они не доказывают.

4. Оценка. Модель вызывается отдельно для каждой открытой роли: она видит
   проект, одну оцениваемую роль и студента и по рубрике выбирает уровень
   0–5 именно для этой роли. Итоговый уровень — лучший по ролям. Если открытых
   ролей нет, уровень 0 без вызова модели.

5. Результаты пишутся в tev1_results.json и .csv, в консоль выводится
   сравнение с expected_score: точное совпадение, ошибка не больше 1, MAE,
   средняя ошибка со знаком и матрица ошибок.

Запускайте python3 main.py из каталога с tests.json и projects.json.
См. README.md для запуска без перезаписи сохранённых результатов.
"""

import csv
import json
import re
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path


# --- Настройки ---------------------------------------------------------------

DATASET_PATH = Path("tests.json")
PROJECTS_PATH = Path("projects.json")
JSON_OUTPUT_PATH = Path("tev1_results.json")
CSV_OUTPUT_PATH = Path("tev1_results.csv")

# Локальный Ollama отдаёт /v1/systemone в том же формате, что и TypeSafe API.
OLLAMA_BASE_URL = "http://127.0.0.1:11434"
OLLAMA_MODEL = "tev1-8k"

# Ollama молча обрезает промпт, не влезший в контекст, поэтому следим за длиной:
# num_ctx модели, ~2,5 символа русского текста на токен, запас на обвязку и ответ.
CONTEXT_TOKENS = 8192
CHARS_PER_TOKEN = 2.5
CONTEXT_RESERVE = 1000

LEVELS = range(6)  # уровни 0–5


# --- Рубрика -----------------------------------------------------------------

ROLE_RUBRIC = """\
На входе два текста: «project» — проект и одна оцениваемая роль, «student» — профиль студента.
Определи, насколько студент подходит ИМЕННО оцениваемой роли. Ответ — уровень от 0 до 5.
Сильные стороны студента в других направлениях (аналитика, дизайн, ML, предметная область и т. п.) \
не учитывай, если они не относятся к оцениваемой роли. Роль нужна проекту, даже если описание \
проекта это направление не упоминает.

1. Основная компетенция роли — работа, ради которой роль существует:
Frontend — веб-интерфейсы на JS/TS-фреймворке; Backend — серверный код (API, бизнес-логика, \
база данных); Mobile — мобильные приложения; ML-инженер — обучение и применение моделей \
машинного обучения; QA — тестирование программного обеспечения; Аналитик — требования и процессы \
ИТ-продукта; Дизайнер — проектирование интерфейсов цифрового продукта (UI/UX). Для других ролей \
выведи компетенцию из названия и навыков.
Языки и фреймворки в списке роли — альтернативы: достаточно владеть одним из них. Разные виды \
работ (например, ручное тестирование и автотесты) — не альтернативы.
Вспомогательные инструменты (Docker, Kafka, CI/CD, TanStack Query, HTML/CSS, Postman, Photoshop \
и т. п.) не заменяют основную компетенцию, а их отсутствие не снижает уровень.

2. Доказательства. Главный источник — раздел «О себе»: что студент лично сделал. Опыт, \
описанный в тексте, засчитывай, даже если такого навыка нет в списке. Навык из списка без \
описания опыта заявлен, но не подтверждён. Если громкая общая фраза («сам разработал», «год \
коммерческой разработки») расходится с конкретным описанием вклада, оценивай только конкретный \
вклад. Похожие слова из другой области роль не подтверждают: контроль качества материалов — \
не тестирование ПО, обработка фотографий — не проектирование интерфейсов, администрирование \
серверов — не серверная разработка, работа пользователем или специалистом предметной области — \
не разработка.

3. Уровни.
5 — всё, что нужно для уровня 4, и вдобавок студент уже решал в этой роли именно ту задачу, \
которая составляет суть проекта, и описал результат.
4 — серьёзная практика в этой роли: стажировка, работа, продукт с реальными пользователями или \
крупный проект, где студент лично выполнял ключевые задачи роли и описал их.
3 — содержательный проект с командой, заказчиком или реальными пользователями, где студент сам \
сделал несколько нетривиальных задач роли; либо сильный опыт на стеке не из списка роли при том \
же языке (или JavaScript → TypeScript) и той же платформе.
2 — соответствие правдоподобно, но не подтверждено: только начальный опыт — курс, туториал, \
учебное задание, летняя школа, пет-проект с типовой функциональностью (список дел, заметки, \
простой сайт или бот), даже если он доведён до конца; навыки без описания опыта или описаны \
общими словами; сильный опыт на другом языке программирования; выполнена только часть работ \
роли, а основной студент явно не занимался.
1 — основная компетенция роли не подтверждена: только вспомогательные инструменты, интерес, \
теория, совпадение слов из другой области или опыт в другом направлении.
0 — нет ничего связанного с этой ролью.

Примеры (не из оцениваемых данных).
— Роль Frontend (React, TypeScript), проект — интерактивная карта кампуса. Студент полгода в \
компании делал на React картографический интерфейс городского сервиса: слои, маршруты, поиск. → 5.
— Роль Backend (Python, Go, PostgreSQL). Студент полгода на стажировке писал на Go сервис \
платежей: API, миграции, обработку ошибок. → 4.
— Роль Frontend (React, TypeScript). Студент на Angular и TypeScript в команде сделал для \
кафедры личный кабинет с формами, фильтрами и загрузкой данных с сервера. → 3.
— Роль Backend (Java, PostgreSQL). Студент по курсу сделал REST-сервис учёта книг из двух \
таблиц, в команде не работал. → 2.
— Роль Frontend (React, TypeScript). В навыках React и TypeScript, о себе: «Фронтендер». → 2.
— Роль Mobile (Kotlin, Flutter). Студент год пишет приложения для iOS на Swift. → 2.
— Роль Backend (Node.js). Студент пишет «сам разработал CRM для клиники», а ниже уточняет, \
что в команде поменял цвета кнопок и тексты. → 1.
— Роль Аналитик (BPMN, SQL). Студент — сильный backend-разработчик, требованиями не занимался. → 1.
— Роль QA (ручное тестирование, автотесты). Студент работает лаборантом и проверяет образцы \
бетона на прочность. → 1.

Не придумывай требования, которых нет во входных данных."""

ROLE_CRITERIA = {
    "5": "Уровень 4 и вдобавок опыт решения в этой роли именно той задачи, которая составляет суть проекта.",
    "4": "Основная компетенция роли подтверждена серьёзной практикой с описанным личным вкладом.",
    "3": "Содержательный проект с командой, заказчиком или пользователями, несколько нетривиальных задач роли.",
    "2": "Только начальный опыт, навыки без описания, другой язык или часть работ роли.",
    "1": "Основная компетенция роли не подтверждена.",
    "0": "Нет ничего связанного с этой ролью.",
}

# Постоянная часть промпта — для оценки его длины.
STATIC_PROMPT = ROLE_RUBRIC + "\n".join(ROLE_CRITERIA.values())


# --- Текстовые помощники -----------------------------------------------------

NAME_KEYS = ("name", "title", "skillName", "tagName", "roleTypeName", "label", "value", "text")


def clean(text: str) -> str:
    """Убирает HTML-теги и лишние пробелы."""
    return re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", text)).strip()


def to_text(value) -> str:
    """Строка из строки, числа, списка или словаря с полем-именем (name, tagName…)."""
    if value is None:
        return ""
    if isinstance(value, str):
        return clean(value)
    if isinstance(value, bool):
        return "да" if value else "нет"
    if isinstance(value, (int, float)):
        return str(value)
    if isinstance(value, dict):
        name = next((value[key] for key in NAME_KEYS if value.get(key) not in (None, "", [], {})), None)
        return to_text(name)
    if isinstance(value, list):
        return ", ".join(text for text in map(to_text, value) if text)
    return str(value)


def estimate_tokens(*texts: str) -> int:
    return int(sum(map(len, texts)) / CHARS_PER_TOKEN)


# --- Загрузка ----------------------------------------------------------------

def load_records(path: Path) -> list[dict]:
    """Кейсы из JSON-массива, {"testCases"/"records": [...]} или JSONL."""
    content = path.read_text(encoding="utf-8").strip()
    try:
        data = json.loads(content)
    except json.JSONDecodeError:
        return [json.loads(line) for line in content.splitlines() if line.strip()]
    if isinstance(data, dict):
        data = data.get("testCases", data.get("records"))
    if not isinstance(data, list):
        raise ValueError(f"Нераспознанный формат датасета: {path}")
    return data


PROJECT_CONTAINER_KEYS = ("hits", "projects", "items", "data", "results", "records", "content")


def find_projects(data) -> list[dict]:
    """Ищет список проектов в ответе API: {"hits": [...]}, список, один проект,
    словарь {projectId: проект} или те же формы, вложенные глубже."""
    if isinstance(data, list):
        return [item for item in data if isinstance(item, dict) and "id" in item]
    if not isinstance(data, dict):
        return []

    def is_project(value) -> bool:
        return isinstance(value, dict) and any(key in value for key in ("meta", "roles", "title"))

    for key in PROJECT_CONTAINER_KEYS:
        if found := find_projects(data.get(key)):
            return found
    if "id" in data and is_project(data):
        return [data]
    if data and all(map(is_project, data.values())):
        return [{"id": key, **value} for key, value in data.items()]
    for value in data.values():
        if found := find_projects(value):
            return found
    return []


def load_projects(path: Path) -> dict[str, dict]:
    projects = find_projects(json.loads(path.read_text(encoding="utf-8")))
    if not projects:
        raise ValueError(f"В {path} не найдено проектов. Добавьте ключ в PROJECT_CONTAINER_KEYS.")
    return {str(project["id"]): project for project in projects}


# --- Проект ------------------------------------------------------------------
# Структура проекта в API:
#   meta.title, meta.description — название и описание;
#   prdMeta.* — цели, требования, аудитория, план;
#   roles[]: roleType.name, skills[].skillName, placesCount и places — список
#   уже занявших место, поэтому свободно placesCount − len(places).

PROJECT_TYPES = {"Study": "учебный проект", "Case": "кейс от партнёра", "Real": "реальный проект заказчика"}

# Порядок и подписи полей prdMeta. Неизвестные поля тоже попадут в текст
# под своим именем, чтобы новое поле API не потерялось молча.
PRD_FIELDS = {
    "productVision": "Видение продукта",
    "prerequisites": "Предпосылки",
    "problemStatement": "Постановка задачи",
    "projectGoal": "Цель проекта",
    "businessGoal": "Бизнес-цель",
    "keyFunctionality": "Ключевая функциональность и результаты",
    "functional": "Функциональные требования",
    "nonFunctional": "Нефункциональные требования",
    "projectPlan": "План проекта",
    "businessMetrics": "Бизнес-метрики",
    "audience": "Аудитория",
}


@dataclass
class ProjectView:
    context: str                       # описание проекта без ролей
    open_roles: list[str]              # «Название: навыки» для каждой открытой роли
    warnings: list[str] = field(default_factory=list)

    def for_role(self, role: str) -> str:
        """Текст проекта с одной оцениваемой ролью — то, что получает модель."""
        return f"{self.context}\nОцениваемая роль: {role}"

    @property
    def text(self) -> str:
        """Проект со всеми открытыми ролями — для оценки длины промпта."""
        roles = "\n".join(f"- {role}" for role in self.open_roles) or "- нет"
        return f"{self.context}\nОткрытые роли:\n{roles}"


def audience_text(item) -> str:
    if not isinstance(item, dict):
        return to_text(item)
    title, description = to_text(item.get("title")), to_text(item.get("description"))
    low, high = item.get("minAge"), item.get("maxAge")
    age = f"{low}–{high} лет" if low and high else ""
    head = f"{title} ({age})" if title and age else title or age
    return f"{head}: {description}" if head and description else head or description


def describe_prd(prd: dict) -> list[str]:
    """Поля prdMeta в виде «Подпись: текст» или «Подпись:» со списком пунктов."""
    parts = []
    for key in [*PRD_FIELDS, *(key for key in prd if key not in PRD_FIELDS)]:
        value, label = prd.get(key), PRD_FIELDS.get(key, key)
        if isinstance(value, list):
            to_line = audience_text if key == "audience" else to_text
            lines = [line for line in map(to_line, value) if line]
        else:
            lines = [text] if (text := to_text(value)) else []
        if not lines:
            continue
        if isinstance(value, list):
            parts.append(f"{label}:\n" + "\n".join(f"- {line}" for line in lines))
        else:
            parts.append(f"{label}: {lines[0]}")
    return parts


def split_roles(roles) -> tuple[list[str], list[str]]:
    """(открытые роли «Название: навыки», предупреждения). Занятые роли пропускаются."""
    if not isinstance(roles, list):
        return [], ["в проекте нет списка roles"]

    open_roles, warnings = [], []
    for role in filter(lambda item: isinstance(item, dict), roles):
        name = to_text((role.get("roleType") or {}).get("name")) or to_text(role.get("roleTypeName")) or "Без названия"
        count, taken = role.get("placesCount"), role.get("places")
        if isinstance(count, int) and not isinstance(count, bool) and isinstance(taken, list):
            if count - len(taken) <= 0:
                continue
        else:
            warnings.append(f"занятость роли «{name}» не определена — считаю её открытой")
        skills = to_text(role.get("skills"))
        open_roles.append(f"{name}: {skills}" if skills else name)

    return open_roles, warnings


def build_project_view(project: dict) -> ProjectView:
    open_roles, warnings = split_roles(project.get("roles"))
    meta, prd = project.get("meta") or {}, project.get("prdMeta") or {}

    title = to_text(meta.get("title"))
    description = to_text(meta.get("description"))
    primary_tag = to_text(project.get("primaryTag"))
    tags = to_text(project.get("tags"))
    if not title:
        warnings.append("нет названия (meta.title)")
    if not description and not prd:
        warnings.append("нет описания ни в meta.description, ни в prdMeta")

    lines = [
        title and f"Название: {title}",
        (kind := PROJECT_TYPES.get(project.get("type"))) and f"Тип: {kind}",
        (partner := to_text((project.get("partner") or {}).get("name"))) and f"Партнёр: {partner}",
        primary_tag and f"Основной тег: {primary_tag}",
        tags and f"Теги: {tags}",
        description and f"Описание: {description}",
        *describe_prd(prd),
    ]
    context = "\n".join(line for line in lines if line)
    return ProjectView(context, open_roles, warnings)


# --- Студент -----------------------------------------------------------------

def build_student_text(student: dict) -> str:
    """Курс, школа, навыки и «О себе». Имя, контакты, группа и портфолио
    не передаются: навыков они не доказывают и только добавляют шум."""
    meta = student.get("meta") or {}
    info = (student.get("roles") or {}).get("Student") or {}

    skills = [
        f"- {to_text(block.get('roleTypeName')) or 'Без роли'}: {names}"
        for block in meta.get("skills") or []
        if (names := to_text(block.get("skills")))
    ]
    bio = clean(meta.get("bio") or "")
    return "\n".join([
        f"Курс: {to_text(info.get('course')) or 'не указан'}; "
        f"школа: {to_text(info.get('school')) or 'не указана'}",
        "Навыки, заявленные в профиле:\n" + "\n".join(skills) if skills else "Навыки в профиле не указаны.",
        f"О себе: {bio or 'не заполнено'}",
    ])


# --- Оценка ------------------------------------------------------------------

def parse_level(value) -> int:
    match = re.search(r"\d", str(value))
    if not match or int(match.group()) not in LEVELS:
        raise ValueError(f"Неизвестный уровень: {value!r}")
    return int(match.group())


def evaluate_case(client, choice, view: ProjectView, student_text: str) -> dict[str, int]:
    """Уровень студента по каждой открытой роли — отдельный вызов модели на роль."""
    levels = {}
    for role in view.open_roles:
        result = client.system_one(
            state={"project": view.for_role(role), "student": student_text},
            questions={"level": choice},
        )
        # Две открытые роли с одним названием, но разными навыками — берём лучшую.
        name, level = role.split(":")[0], parse_level(result.choices["level"].choice)
        levels[name] = max(level, levels.get(name, 0))
    return levels


def evaluate(records: list[dict], projects: dict[str, dict]) -> list[dict]:
    from typesafe_sdk import Choice, TypeSafeClient

    # Локальный сервер ключ не проверяет, но SDK требует непустую строку.
    client = TypeSafeClient(api_key="ollama", base_url=OLLAMA_BASE_URL, model=OLLAMA_MODEL, timeout=120)
    choice = Choice(instructions=ROLE_RUBRIC, criteria=ROLE_CRITERIA)
    views: dict[str, ProjectView] = {}
    results = []

    for index, record in enumerate(records, start=1):
        case_id = record.get("testCaseId", f"case_{index}")
        project_id = str(record.get("projectId", ""))
        expected = record.get("expected_score")
        row = {
            "id": case_id, "projectId": project_id,
            "trick_description": record.get("trick_description", ""),
            "expected_score": expected, "level": None, "role_levels": "",
            "prompt_tokens_est": None, "note": "", "error": None,
        }
        print(f"[{index}/{len(records)}] {case_id}...")

        try:
            if project_id not in projects:
                raise ValueError(f"Проект {project_id!r} не найден в каталоге")
            if project_id not in views:
                views[project_id] = build_project_view(projects[project_id])
                for warning in views[project_id].warnings:
                    print(f"  ВНИМАНИЕ (проект {project_id}): {warning}")
            view = views[project_id]
            student_text = build_student_text(record.get("student", {}))

            row["prompt_tokens_est"] = estimate_tokens(STATIC_PROMPT, view.text, student_text)
            if row["prompt_tokens_est"] > CONTEXT_TOKENS - CONTEXT_RESERVE:
                print(f"  ВНИМАНИЕ: ~{row['prompt_tokens_est']} токенов, промпт может быть обрезан")

            if view.open_roles:
                levels = evaluate_case(client, choice, view, student_text)
                row["level"] = max(levels.values())
                row["role_levels"] = "; ".join(f"{role} {level}" for role, level in levels.items())
            else:
                row["level"] = 0
                row["note"] = "нет открытых ролей, модель не вызывалась"

            line = f"  Уровень {row['level']}"
            if row["role_levels"]:
                line += f" (роли: {row['role_levels']})"
            if row["note"]:
                line += f" — {row['note']}"
            if expected is not None:
                line += f"; цель {expected}, Δ {row['level'] - expected:+d}"
            print(line)
        except Exception as exc:
            row["error"] = str(exc)
            print(f"  Ошибка: {exc}")

        results.append(row)
    return results


# --- Вывод -------------------------------------------------------------------

def save(results: list[dict]) -> None:
    JSON_OUTPUT_PATH.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
    with CSV_OUTPUT_PATH.open("w", encoding="utf-8-sig", newline="") as file:
        writer = csv.DictWriter(file, fieldnames=list(results[0]))
        writer.writeheader()
        writer.writerows(results)


def report(results: list[dict]) -> None:
    scored = [row for row in results if row["level"] is not None and row["expected_score"] is not None]
    overflow = sum((row["prompt_tokens_est"] or 0) > CONTEXT_TOKENS - CONTEXT_RESERVE for row in results)

    print("\n=== Итоги ===")
    print(f"Всего записей: {len(results)}")
    print(f"Оценено с expected_score: {len(scored)}")
    print(f"Ошибок обработки: {sum(row['error'] is not None for row in results)}")
    if overflow:
        print(f"Возможное переполнение контекста: {overflow} кейсов")
    if not scored:
        print("Метрики не рассчитаны: нет успешно обработанных записей с expected_score.")
        return

    diffs = [row["level"] - row["expected_score"] for row in scored]
    total = len(diffs)
    print(f"Точное совпадение уровня: {sum(d == 0 for d in diffs) / total:.1%}")
    print(f"Ошибка не больше 1: {sum(abs(d) <= 1 for d in diffs) / total:.1%}")
    print(f"MAE: {sum(map(abs, diffs)) / total:.2f}")
    print(f"Средняя ошибка: {sum(diffs) / total:+.2f} (минус — модель занижает)")
    print(f"Занижено: {sum(d < 0 for d in diffs)}, завышено: {sum(d > 0 for d in diffs)}")

    print("\nТочное совпадение по целевому уровню:")
    for target in LEVELS:
        rows = [row for row in scored if row["expected_score"] == target]
        if rows:
            share = sum(row["level"] == target for row in rows) / len(rows)
            print(f"  {target}: {share:.1%} ({len(rows)} прим.)")

    pairs = Counter((row["expected_score"], row["level"]) for row in scored)
    print("\nМатрица ошибок (строки — цель, столбцы — уровень модели):")
    print(" " * 5 + "".join(f"{level:>5}" for level in LEVELS))
    for target in LEVELS:
        print(f"{target:<5}" + "".join(f"{pairs[(target, level)]:>5}" for level in LEVELS))

    print(f"\nJSON: {JSON_OUTPUT_PATH}\nCSV:  {CSV_OUTPUT_PATH}")


# --- Запуск ------------------------------------------------------------------

def main() -> None:
    records = load_records(DATASET_PATH)
    if not records:
        raise ValueError("Нет записей для оценки.")
    results = evaluate(records, load_projects(PROJECTS_PATH))
    save(results)
    report(results)


if __name__ == "__main__":
    main()
