"""UI texts: every string in all languages, the same placeholders, and never an em dash."""
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

RES = Path(__file__).resolve().parents[1] / "res"
LANGUAGES = ("values", "values-pt", "values-es", "values-ru")


def read_strings(folder):
    return {e.get("name"): e.text or "" for e in ET.parse(RES / folder / "strings.xml").getroot() if e.tag == "string"}


class StringsTest(unittest.TestCase):
    def test_both_languages_have_the_same_strings(self):
        english, portuguese, spanish, russian = (read_strings(f) for f in LANGUAGES)
        self.assertEqual(set(english), set(portuguese))
        self.assertEqual(set(english), set(russian))
        # Spanish so far covers only the Google certification page; the rest falls back to English.
        self.assertLessEqual(set(spanish), set(english))

    def test_placeholders_match(self):
        english, *others = (read_strings(f) for f in LANGUAGES)
        for other in others:
            for name, text in other.items():
                self.assertEqual(sorted(re.findall(r"%\d\$(?:\.\d+)?[sdf]", english[name])), sorted(re.findall(r"%\d\$(?:\.\d+)?[sdf]", text)),
                                 name)

    def test_no_em_dash(self):
        for folder in LANGUAGES:
            for name, text in read_strings(folder).items():
                self.assertNotIn("—", text, f"{folder}/{name}")


if __name__ == "__main__":
    unittest.main()
