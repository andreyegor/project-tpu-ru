import io
import subprocess
import tempfile
import unittest
from contextlib import ExitStack, redirect_stderr, redirect_stdout
from datetime import date
from pathlib import Path
from unittest.mock import patch

from local_modules import oauth, seed

TODAY = date(2028, 2, 22)


class SnapshotTests(unittest.TestCase):
    def setUp(self):
        self.data = seed.load_snapshot()
        self.catalogs = self.data["catalogs"]
        self.projects = {p["id"]: p for p in self.data["projects"]}
        self.study = self.projects["j-9xik6V"]
        self.case = self.projects["XnOVKCvP"]

    def assert_invalid_fields(self, record, cases):
        for key, value, message in cases:
            with (
                self.subTest(field=key, expected=message),
                patch.dict(record, {key: value}),
                self.assertRaisesRegex(ValueError, message),
            ):
                seed.validate_snapshot(self.data)

    def test_seed_accounts_and_student_profile_match_the_login_stub(self):
        accounts = seed.local_accounts()
        self.assertEqual([a["user_id"] for a in accounts], list(range(1, 9)))
        self.assertEqual([a["code"] for a in accounts], [code for code, _ in oauth.ACCOUNTS])
        roles = [
            {"Admin", "Mentor"},
            {"Default", "Student"},
            {"Default", "Mentor"},
            {"Default", "Moderator"},
            {"Default", "Teacher"},
            {"Default", "Curator"},
            {"Default"},
            {"Default", "Roop"},
        ]
        for account, expected in zip(accounts, roles):
            self.assertEqual(account["email"], account["code"] + "@local.test")
            self.assertCountEqual(account["roles"], expected)
            self.assertEqual("student" in account, "Student" in expected)
        self.assertEqual(accounts[1]["student"], {"course_id": 2, "school": "ИШИТР", "study_group": "ЛТ-401"})

    def test_checkpoint_dates_are_relative_and_shared_by_period(self):
        rows = seed.checkpoint_rows(self.data, TODAY)
        self.assertEqual(set(rows), set(seed.CONTRACT_PROJECTS))
        self.assertEqual(len({entry[0] for group in rows.values() for entry in group}), 3)
        upcoming = rows["XnOVKCvP"]
        self.assertEqual(upcoming, rows["y4LZHC84"])
        self.assertEqual(
            [row[2] for row in upcoming], [date(2028, 2, 29), date(2028, 3, 5), date(2028, 3, 28)]
        )
        self.assertTrue(all(row[2] < TODAY for row in rows["mIADnl56"]))
        self.assertLess(rows["j-9xik6V"][0][2], TODAY)
        self.assertGreater(rows["j-9xik6V"][-1][2], TODAY)

    def test_deterministic_transaction_uses_escaped_values_and_guards_ownership(self):
        self.study["meta"]["title"] = "Курс O'Reilly по разработке систем учёта проектов"
        sql = seed.build_sql(self.data, TODAY)
        self.assertEqual(seed.build_sql(self.data, TODAY), sql)
        self.assertEqual(sql.count("BEGIN;"), 1)
        self.assertEqual(sql.count("COMMIT;"), 1)
        self.assertTrue(sql.rstrip().endswith("COMMIT;"))
        self.assertIn("Курс O''Reilly", sql)
        self.assertIn("2028-02-29", sql)
        self.assertIn("ON CONFLICT", sql)
        self.assertLess(sql.index("LOCK TABLE"), sql.index("INSERT INTO"))
        self.assertLess(sql.index("RAISE EXCEPTION"), sql.index("INSERT INTO"))
        for project_id in self.projects:
            self.assertIn(project_id, sql)

    def test_invalid_source_personal_data_and_absolute_dates_are_refused(self):
        with self.assertRaisesRegex(ValueError, "корень"):
            seed.validate_snapshot([])
        self.assert_invalid_fields(
            self.data,
            [
                ("sourceUrl", "https://example.test", "sourceUrl"),
                ("catalogs", None, "catalogs"),
                ("projects", None, "projects"),
                ("note", "2028-02-29", "дата"),
                ("note", "FakePaSSword", "запрещённый"),
                ("note", "Егор", "профиля"),
                ("note", seed.FORBIDDEN_USER_IDS[0], "production"),
                ("note", "\0", "нулевой байт"),
            ],
        )

    def test_catalogs_must_have_expected_sizes_and_unique_ids_and_names(self):
        for name in ("tagGroups", "tags", "platforms", "roleTypes", "skills", "partners"):
            self.assert_invalid_fields(self.catalogs, [(name, [], name)])
        self.assert_invalid_fields(self.catalogs, [("tags", [None], "список объектов")])
        for items, key in (
            (self.catalogs["tags"][0]["tags"], "tagId"),
            (self.catalogs["tags"][0]["tags"], "tagName"),
            (self.catalogs["roleTypes"], "id"),
            (self.catalogs["roleTypes"], "name"),
            (self.catalogs["skills"], "skillId"),
            (self.catalogs["partners"], "id"),
            ([item for group in self.catalogs["platforms"] for item in group["platforms"]], "platformId"),
        ):
            self.assert_invalid_fields(items[0], [(key, items[1][key], "дубликат")])

    def test_references_to_unknown_catalog_entries_are_rejected(self):
        unknown = "0" * 16
        self.assert_invalid_fields(
            self.catalogs["tags"][0]["tags"][0], [("groupId", unknown, "вне tagGroups")]
        )
        self.assert_invalid_fields(self.catalogs["skills"][0], [("roleTypeId", unknown, "вне roleTypes")])
        self.assert_invalid_fields(
            self.catalogs["platforms"][0]["platforms"][0],
            [
                ("category", "Unknown", "категория"),
                ("platformId", "bad", "NanoId"),
            ],
        )
        self.assert_invalid_fields(
            self.study["partner"],
            [
                ("projectPartnerId", "missing", "вне catalogs.partners"),
                ("name", "", "имя партнёра"),
            ],
        )
        self.assert_invalid_fields(
            self.study,
            [
                ("repository", [], "пустой repository"),
                ("taskTracker", self.study["repository"], "platformId"),
                ("primaryTag", {"tagId": unknown}, "primaryTag"),
                ("tags", [self.study["primaryTag"]], "совпадает с primaryTag"),
            ],
        )
        self.assert_invalid_fields(self.study["repository"][0], [("url", "ftp://example.test", "HTTP")])

    def test_snapshot_rejects_replaced_projects_or_real_user_state(self):
        projects = self.data["projects"]
        self.assert_invalid_fields(
            self.data,
            [
                ("projects", projects[:-1], "ровно 8"),
                ("projects", [None, *projects[1:]], "элемент"),
                ("projects", [projects[1], *projects[1:]], "дубликат id"),
            ],
        )
        self.assert_invalid_fields(
            self.study,
            [
                ("id", "", "пустой id"),
                ("id", seed.EXCLUDED_PROJECT_IDS[0], "excluded"),
                ("id", "unknown", "вне контракта"),
                ("type", "Case", "type"),
                ("status", "Draft", "status"),
                ("ownerId", 1, "ментором"),
                ("isLikedByMe", True, "isLikedByMe"),
                ("isPromoted", True, "isPromoted"),
                ("meta", None, "meta"),
                ("partner", None, "partner"),
                ("roles", [], "ролей нет"),
            ],
        )

    def test_team_places_skills_and_role_types_must_match(self):
        role, other = self.study["roles"][:2]
        self.assert_invalid_fields(
            self.study, [("roles", [None], "роль"), ("roles", [role, role], "дубликат roleId")]
        )
        self.assert_invalid_fields(
            role,
            [
                ("minPlacesCount", -1, "minPlacesCount"),
                ("placesCount", True, "placesCount"),
                ("minPlacesCount", role["placesCount"] + 1, "placesCount"),
                ("placesCount", 2**31, "placesCount"),
                ("roleType", None, "roleType"),
                ("roleType", {"id": "missing"}, "вне catalogs.roleTypes"),
                ("placeUserIds", [2], "места команды"),
                ("places", [1], "места команды"),
                ("isAppliedByMe", False, "isAppliedByMe"),
                ("skills", [{"skillId": "0" * 16}], "навык"),
                ("roleId", other["roleId"], "дубликат roleId"),
            ],
        )

    def test_periods_and_items_must_have_consistent_ids_names_and_dates(self):
        period = self.case["checkpoints"]
        items = period["checkpoints"]
        self.assert_invalid_fields(
            self.case,
            [
                ("checkpointOffsets", [1, 2, 3], "checkpointOffsets"),
                ("checkpoints", None, "отсутствует checkpoints"),
                ("customCheckpoints", [{}], "customCheckpoints"),
            ],
        )
        self.assert_invalid_fields(
            period,
            [
                ("id", "wrong", "checkpoints.id"),
                ("checkpoints", items[:-1], "число чекпоинтов"),
            ],
        )
        self.assert_invalid_fields(
            items[0],
            [
                ("title", items[1]["title"], "дубликат title"),
                ("title", "Другое название", "разные названия"),
                ("deadlineOffsetDays", 0, "offsets"),
            ],
        )

    def test_requirements_and_audience_depend_on_project_type(self):
        self.assert_invalid_fields(self.study, [("prdMeta", None, "prdMeta")])
        self.assert_invalid_fields(
            self.study["meta"], [("title", "short", "длина"), ("description", "x" * 501, "длина")]
        )
        self.assert_invalid_fields(
            self.study["prdMeta"],
            [
                ("keyFunctionality", ["x" * 30] * 7, "список"),
                ("audience", [{}], "для Study"),
            ],
        )
        self.assert_invalid_fields(self.case["prdMeta"], [("audience", [], "сегментов")])
        self.assert_invalid_fields(self.case["prdMeta"]["audience"][0], [("minAge", True, "целое число")])


class SeedCliTests(unittest.TestCase):
    def setUp(self):
        contexts = ExitStack()
        self.addCleanup(contexts.close)
        contexts.enter_context(redirect_stdout(io.StringIO()))
        self.errors = contexts.enter_context(redirect_stderr(io.StringIO()))
        self.run_command = contexts.enter_context(patch.object(seed.subprocess, "run"))

    def test_only_selected_project_receives_a_single_transaction_on_stdin(self):
        self.assertEqual(seed.main(["--compose-project", "isolated"]), 0)
        self.run_command.assert_called_once()
        (cmd,), kwargs = self.run_command.call_args
        self.assertEqual(
            cmd,
            [
                "docker",
                "compose",
                "-f",
                "infra/local/compose.yml",
                "--project-name",
                "isolated",
                "exec",
                "-T",
                "postgres",
                "psql",
                "-U",
                "docker",
                "-d",
                "mydb",
                "-v",
                "ON_ERROR_STOP=1",
            ],
        )
        self.assertTrue(kwargs["check"])
        self.assertEqual(kwargs["cwd"], str(seed.REPO_ROOT))
        self.assertIn("BEGIN;", kwargs["input"])
        self.assertTrue(kwargs["input"].endswith("COMMIT;\n"))

    def test_invalid_input_never_invokes_docker(self):
        with self.assertRaises(SystemExit) as exc:
            seed.main(["--compose-project", "bad name"])
        self.assertEqual(exc.exception.code, 2)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "data.json"
            for content in (None, "not json", "{}"):
                if content is not None:
                    path.write_text(content, encoding="utf-8")
                self.assertEqual(seed.main(["--snapshot", str(path)]), 2)
        self.run_command.assert_not_called()

    def test_process_failures_are_reported_to_the_caller(self):
        self.run_command.side_effect = [FileNotFoundError(), subprocess.CalledProcessError(17, ["psql"])]
        self.assertEqual(seed.main([]), 1)
        self.assertIn("docker/cli", self.errors.getvalue())
        self.assertEqual(seed.main([]), 17)
        self.assertIn("откат транзакции", self.errors.getvalue())
