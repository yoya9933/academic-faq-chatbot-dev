"""Standard-library contract tests for the standalone intent-service app."""
import importlib.util
import sys
import types
import unittest
from pathlib import Path
from unittest.mock import patch


class FakeFastAPI:
    def __init__(self, *args, **kwargs):
        pass

    def get(self, *args, **kwargs):
        return lambda fn: fn

    def post(self, *args, **kwargs):
        return lambda fn: fn


class FakeFieldInfo:
    def __init__(self, *, default=None, min_length=None, max_length=None, **kwargs):
        self.default = default
        self.min_length = min_length
        self.max_length = max_length
        self.kwargs = kwargs


def fake_field(*, default=None, min_length=None, max_length=None, **kwargs):
    return FakeFieldInfo(
        default=default,
        min_length=min_length,
        max_length=max_length,
        **kwargs,
    )


def fake_field_validator(*args, **kwargs):
    return lambda fn: fn


class FakeBaseModel:
    pass


def load_intent_service_app():
    intent_dir = Path(__file__).resolve().parents[2] / "intent-service"
    fastapi = types.ModuleType("fastapi")
    fastapi.FastAPI = FakeFastAPI
    pydantic = types.ModuleType("pydantic")
    pydantic.BaseModel = FakeBaseModel
    pydantic.Field = fake_field
    pydantic.field_validator = fake_field_validator
    stubs = {
        "httpx": types.ModuleType("httpx"),
        "fastapi": fastapi,
        "pydantic": pydantic,
    }
    with patch.dict(sys.modules, stubs):
        sys.path.insert(0, str(intent_dir))
        try:
            spec = importlib.util.spec_from_file_location(
                "intent_service_app_for_test", intent_dir / "app.py"
            )
            module = importlib.util.module_from_spec(spec)
            spec.loader.exec_module(module)
            return module
        finally:
            sys.path.remove(str(intent_dir))


class IntentServiceContractTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.app_module = load_intent_service_app()
        cls.question_field = cls.app_module.IntentRequest.__dict__["question"]

    def test_question_limit_matches_java_resolved_question_limit(self):
        self.assertEqual(self.question_field.min_length, 1)
        self.assertEqual(self.question_field.max_length, 1000)

    def test_question_normalization_strips_control_characters_and_whitespace(self):
        normalized = self.app_module.IntentRequest.normalize_question("  校學士\n\t如何申請？  ")
        self.assertEqual(normalized, "校學士 如何申請？")

    def test_blank_question_is_rejected(self):
        with self.assertRaises(ValueError):
            self.app_module.IntentRequest.normalize_question(" \t\n ")


if __name__ == "__main__":
    unittest.main()
