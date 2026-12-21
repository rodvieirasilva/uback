#!/usr/bin/env python3
"""Minimal JSON Schema 2020-12 validator for ``config.schema.json``.

``jsonschema`` is not part of this repo's tooling, so this module implements the
subset the config schema uses: ``$ref``/``$defs``, ``type``, ``properties``,
``required``, ``additionalProperties``, ``items``, ``enum``, ``const``,
``pattern``, ``minimum``/``maximum``, ``minItems``/``maxItems``/``uniqueItems``,
``allOf``, ``anyOf``, ``oneOf`` and ``if``/``then``/``else``.

Errors are ``"<JSON pointer>: <message>"`` and never contain config values.
"""

from __future__ import annotations

import re
from typing import Any

_JSON_TYPES = {
    "object": dict,
    "array": list,
    "string": str,
    "boolean": bool,
    "null": type(None),
}


def _matches_type(value: Any, name: str) -> bool:
    if name == "integer":
        return isinstance(value, int) and not isinstance(value, bool)
    if name == "number":
        return isinstance(value, (int, float)) and not isinstance(value, bool)
    expected = _JSON_TYPES.get(name)
    return expected is not None and isinstance(value, expected)


def _type_ok(value: Any, declared: Any) -> bool:
    if declared is None:
        return True
    names = declared if isinstance(declared, list) else [declared]
    return any(_matches_type(value, name) for name in names)


def _type_name(value: Any) -> str:
    if isinstance(value, bool):
        return "boolean"
    if isinstance(value, int):
        return "integer"
    if isinstance(value, float):
        return "number"
    if isinstance(value, str):
        return "string"
    if isinstance(value, list):
        return "array"
    if isinstance(value, dict):
        return "object"
    return "null" if value is None else type(value).__name__


def _equal(left: Any, right: Any) -> bool:
    """JSON equality: ``true`` never equals ``1``."""
    if isinstance(left, bool) or isinstance(right, bool):
        return isinstance(left, bool) and isinstance(right, bool) and left == right
    return left == right


def _pointer(path: str) -> str:
    return path or "/"


def _escape(token: str) -> str:
    return token.replace("~", "~0").replace("/", "~1")


class SchemaValidator:
    """Validates one instance against a schema; returns a list of errors."""

    def __init__(self, schema: dict[str, Any]):
        self.schema = schema

    def validate(self, instance: Any) -> list[str]:
        errors: list[str] = []
        self._check(instance, self.schema, "", errors)
        return errors

    def _errors(self, value: Any, schema: Any, path: str) -> list[str]:
        found: list[str] = []
        self._check(value, schema, path, found)
        return found

    def _check(self, value: Any, schema: Any, path: str, errors: list[str]) -> None:
        if schema is True or schema == {}:
            return
        if schema is False:
            errors.append(f"{_pointer(path)}: not allowed")
            return
        if not isinstance(schema, dict):
            return

        if "$ref" in schema:
            self._check(value, self._resolve(schema["$ref"]), path, errors)
        if not _type_ok(value, schema.get("type")):
            names = schema["type"] if isinstance(schema["type"], list) else [schema["type"]]
            expected = " or ".join(str(name) for name in names)
            errors.append(
                f"{_pointer(path)}: expected {expected}, got {_type_name(value)}"
            )
            return

        if "const" in schema and not _equal(value, schema["const"]):
            errors.append(f"{_pointer(path)}: must be {schema['const']!r}")
        if "enum" in schema and not any(_equal(value, option) for option in schema["enum"]):
            allowed = ", ".join(str(option) for option in schema["enum"])
            errors.append(f"{_pointer(path)}: must be one of: {allowed}")

        for branch in schema.get("allOf", []):
            self._check(value, branch, path, errors)
        if "anyOf" in schema:
            self._check_any_of(value, schema["anyOf"], path, errors)
        if "oneOf" in schema:
            self._check_one_of(value, schema["oneOf"], path, errors)
        if "if" in schema:
            branch = "else" if self._errors(value, schema["if"], path) else "then"
            if branch in schema:
                self._check(value, schema[branch], path, errors)

        if isinstance(value, dict):
            self._check_object(value, schema, path, errors)
        if isinstance(value, list):
            self._check_array(value, schema, path, errors)
        if isinstance(value, str):
            self._check_string(value, schema, path, errors)
        if isinstance(value, (int, float)) and not isinstance(value, bool):
            self._check_number(value, schema, path, errors)

    def _check_object(
        self, value: dict, schema: dict, path: str, errors: list[str]
    ) -> None:
        properties = schema.get("properties", {})
        for key in schema.get("required", []):
            if key not in value:
                errors.append(f"{_pointer(path)}: missing required property '{key}'")
        additional = schema.get("additionalProperties", True)
        for key, item in value.items():
            child = f"{path}/{_escape(str(key))}"
            if key in properties:
                self._check(item, properties[key], child, errors)
            elif additional is False:
                errors.append(f"{child}: unexpected property")
            elif isinstance(additional, dict):
                self._check(item, additional, child, errors)

    def _check_array(self, value: list, schema: dict, path: str, errors: list[str]) -> None:
        items = schema.get("items")
        if isinstance(items, dict):
            for index, item in enumerate(value):
                self._check(item, items, f"{path}/{index}", errors)
        if "minItems" in schema and len(value) < schema["minItems"]:
            errors.append(
                f"{_pointer(path)}: expected at least {schema['minItems']} item(s)"
            )
        if "maxItems" in schema and len(value) > schema["maxItems"]:
            errors.append(
                f"{_pointer(path)}: expected at most {schema['maxItems']} item(s)"
            )
        if schema.get("uniqueItems"):
            for index, item in enumerate(value):
                if any(_equal(item, earlier) for earlier in value[:index]):
                    errors.append(f"{path}/{index}: duplicate item")

    def _check_string(self, value: str, schema: dict, path: str, errors: list[str]) -> None:
        if "pattern" in schema and re.search(schema["pattern"], value) is None:
            errors.append(f"{_pointer(path)}: does not match {schema['pattern']!r}")
        if "minLength" in schema and len(value) < schema["minLength"]:
            errors.append(f"{_pointer(path)}: shorter than {schema['minLength']} char(s)")

    def _check_number(self, value: float, schema: dict, path: str, errors: list[str]) -> None:
        if "minimum" in schema and value < schema["minimum"]:
            errors.append(f"{_pointer(path)}: must be >= {schema['minimum']}")
        if "maximum" in schema and value > schema["maximum"]:
            errors.append(f"{_pointer(path)}: must be <= {schema['maximum']}")

    def _check_any_of(
        self, value: Any, branches: list[Any], path: str, errors: list[str]
    ) -> None:
        results = [(branch, self._errors(value, branch, path)) for branch in branches]
        if all(found for _, found in results):
            errors.append(f"{_pointer(path)}: does not match any allowed shape")
            errors.extend(self._best_branch(value, results))

    def _check_one_of(
        self, value: Any, branches: list[Any], path: str, errors: list[str]
    ) -> None:
        results = [(branch, self._errors(value, branch, path)) for branch in branches]
        matching = [found for _, found in results if not found]
        if not matching:
            errors.append(f"{_pointer(path)}: does not match any allowed shape")
            errors.extend(self._best_branch(value, results))
        elif len(matching) > 1:
            errors.append(f"{_pointer(path)}: matches more than one allowed shape")

    @staticmethod
    def _best_branch(value: Any, results: list[tuple[Any, list[str]]]) -> list[str]:
        """Errors of the closest branch, preferring one whose type matches."""
        _, found = min(
            results,
            key=lambda item: (not _type_ok(value, item[0].get("type")), len(item[1])),
        )
        return found

    def _resolve(self, ref: str) -> Any:
        if not ref.startswith("#"):
            raise ValueError(f"only local $ref is supported, got {ref}")
        node: Any = self.schema
        pointer = ref[1:].lstrip("/")
        for token in pointer.split("/") if pointer else []:
            node = node[token.replace("~1", "/").replace("~0", "~")]
        return node
