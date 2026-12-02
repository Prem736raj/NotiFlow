"""Check complete Wellbeing resource coverage and Android positional arguments.

Run from any directory: python -X utf8 scripts/check_wellbeing_locales.py
Uses only the Python standard library; does not read device/user data.
"""

from pathlib import Path
from collections import Counter
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"


def read(directory):
    result = {}
    for path in sorted(directory.glob("*.xml")):
        root = ET.parse(path).getroot()
        if root.tag != "resources":
            continue
        for child in root.findall("string"):
            name = child.attrib["name"]
            assert name not in result, f"Duplicate resource: {name} in {path}"
            result[name] = "".join(child.itertext())
    return result


def main():
    english = read(RES / "values")
    hindi = read(RES / "values-hi")
    wellbeing = {key for key in english if key.startswith("wb_")}
    wellbeing |= {"browser_protection_description", "reduction_accessibility_description",
                  "short_video_accessibility_description"}
    # Include system-facing labels too. The brand is explicitly non-translatable.
    required = {
        child.attrib["name"]
        for path in (RES / "values").glob("*.xml")
        for child in ET.parse(path).getroot().findall("string")
        if child.attrib.get("translatable") != "false"
    }
    assert not required - hindi.keys(), f"Missing Hindi: {sorted(required - hindi.keys())}"
    assert not hindi.keys() - english.keys(), f"Missing default: {sorted(hindi.keys() - english.keys())}"
    argument = re.compile(r"%(\d+)\$[-+0 #,(]*\d*(?:\.\d+)?([a-zA-Z])")
    for key in sorted(required):
        assert english[key].strip() and hindi[key].strip(), f"Empty translation: {key}"
        assert Counter(argument.findall(english[key])) == Counter(argument.findall(hindi[key])), f"Arguments differ: {key}"
    # UI copies must use the resources too: parity alone cannot detect untranslated literals.
    offenders = []
    display_sources = list((ROOT / "app/src/main/java/com/premraj/notiflow/wellbeing").rglob("*.kt"))
    display_sources.append(ROOT / "app/src/main/java/com/premraj/notiflow/ui/PrivacyScreen.kt")
    for path in display_sources:
        for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if re.search(r'(?:Text|setContentTitle|setContentText)\("[A-Za-z]', line):
                offenders.append(f"{path.relative_to(ROOT)}:{number}")
    assert not offenders, f"Hardcoded display text: {offenders}"
    print(f"VERDICT: PASS — {len(wellbeing)} Wellbeing strings and all {len(required)} translatable app strings have English/Hindi coverage and matching arguments; display literal audit passed.")


if __name__ == "__main__":
    main()
