import unittest
from pathlib import Path
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "core/common/src/main/res"

def palette(folder):
    return {e.attrib["name"]: e.text.strip().lstrip("#")
            for e in ET.parse(RES / folder / "ge360_palette.xml").getroot().findall("color")}

def luminance(rgb):
    components = [int(rgb[i:i+2], 16) / 255 for i in (0, 2, 4)]
    linear = [v / 12.92 if v <= .04045 else ((v + .055) / 1.055) ** 2.4 for v in components]
    return sum(a*b for a, b in zip(linear, (.2126, .7152, .0722)))

def contrast(a, b):
    x, y = sorted((luminance(a), luminance(b)))
    return (y + .05) / (x + .05)

class SignaturePaletteTests(unittest.TestCase):
    def test_theme_token_parity(self):
        self.assertEqual(palette("values").keys(), palette("values-night").keys())

    def test_operational_text_contrast(self):
        pairs = [
            ("text", "background"), ("text", "surface"), ("text_secondary", "surface"),
            ("text_secondary", "background"), ("accent", "surface"), ("accent", "primary_soft"),
            ("on_primary", "primary_dark"), ("forest", "forest_soft"), ("on_inverse", "inverse"),
            ("text", "surface_warm"), ("text_secondary", "surface_warm"),
            ("success", "success_soft"), ("warning", "warning_soft"), ("danger", "danger_soft"),
            ("text", "success_soft"), ("text", "warning_soft"), ("text", "danger_soft"),
            ("text_secondary", "success_soft"), ("text_secondary", "warning_soft"),
            ("text_secondary", "danger_soft"), ("text_secondary", "forest_soft"),
        ]
        for folder in ("values", "values-night"):
            colors = palette(folder)
            for foreground, background in pairs:
                with self.subTest(theme=folder, foreground=foreground, background=background):
                    self.assertGreaterEqual(contrast(colors["ge360_"+foreground], colors["ge360_"+background]), 4.5)

if __name__ == "__main__":
    unittest.main()
