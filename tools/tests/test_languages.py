"""Integrity checks for the shared offline interface translations."""

import json
from pathlib import Path
import re
import unittest
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2]
CATALOG = ROOT / "i18n"
RESOURCES = ROOT / "app/src/main/res"
SLOT = re.compile(r"\{[0-9]+\}")
ARGUMENT = re.compile(r"%(?:(\d+)\$)?(?:0\d+|\.\d+)?[dsf]")


def read_json(path):
    def unique(pairs):
        result = dict(pairs)
        if len(result) != len(pairs):
            raise ValueError(f"Duplicate translation key in {path}")
        return result

    return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique)


def android_texts(directory):
    def key(text):
        value = text.replace("\\'", "'").replace('\\"', '"')
        return ARGUMENT.sub(lambda m: "{%d}" % (int(m[1] or "1") - 1), value)

    return {
        item.get("name"): {key(form.text) for form in ([item] if item.tag == "string" else item)}
        for path in directory.glob("*.xml")
        for item in ElementTree.parse(path).getroot()
        if item.tag in ("string", "plurals") and item.get("translatable") != "false"
    }


class InterfaceLanguages(unittest.TestCase):
    def test_existing_android_translations_keep_their_arguments(self):
        def arguments(forms):
            return {slot for form in forms for slot in SLOT.findall(form)}

        english = android_texts(RESOURCES / "values")
        for path in RESOURCES.glob("values-*/strings.xml"):
            translated = android_texts(path.parent)
            for name in english.keys() & translated.keys():
                self.assertEqual(
                    arguments(english[name]), arguments(translated[name]), (path.parent.name, name)
                )
            if path.parent.name == "values-de":
                self.assertFalse(english.keys() - translated.keys())

    def test_shared_languages_match_the_tv_resources(self):
        tags = read_json(CATALOG / "languages.json")
        self.assertEqual(len(tags), len(set(tags)))
        android = {"en"}
        for path in RESOURCES.glob("values-*/strings.xml"):
            qualifier = path.parent.name.removeprefix("values-")
            android.add({"iw": "he", "in": "id"}.get(qualifier, qualifier.replace("-r", "-")))
        self.assertEqual(android, set(tags))
        self.assertEqual(set(tags) - {"de", "en"}, {f.stem for f in CATALOG.glob("*.json")} - {"languages"})

    def test_catalogs_preserve_parameters_and_cover_the_interface(self):
        android = android_texts(RESOURCES / "values")
        # Numbers and padded episode IDs are language-independent.
        neutral = {"S{0}E{1}", "S{0}E{1}-E{2}"}
        desktop = {
            json.loads(f'"{match}"')
            for path in (ROOT / "desktop/src/main").rglob("*.kt")
            for match in re.findall(r'lang\.(?:text|format)\(\s*"((?:\\.|[^"\\])*)"', path.read_text(encoding="utf-8"))
        }
        for tag in read_json(CATALOG / "languages.json"):
            with self.subTest(tag=tag):
                if tag in {"en", "de"}:
                    continue
                texts = read_json(CATALOG / f"{tag}.json")
                for key, translation in texts.items():
                    self.assertTrue(translation.strip(), key)
                    self.assertEqual(sorted(SLOT.findall(key)), sorted(SLOT.findall(translation)), key)
                    self.assertNotRegex(SLOT.sub("", translation), r"[{}]", key)
                # British English only overrides differences from the English defaults.
                if tag == "en-GB":
                    continue
                self.assertFalse(desktop - texts.keys(), desktop - texts.keys())
                qualifier = {"he": "iw", "id": "in"}.get(tag, tag.replace("-", "-r"))
                existing = android_texts(RESOURCES / f"values-{qualifier}")
                missing = {
                    key for name in android.keys() - existing.keys() for key in android[name]
                    if key not in texts and key not in neutral and re.search("[a-zA-Z]", key)
                }
                self.assertFalse(missing, missing)
