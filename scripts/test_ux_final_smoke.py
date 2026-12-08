import unittest
import xml.etree.ElementTree as ET
from ux_final_smoke import center, find_node

class UxSmokeHelpersTest(unittest.TestCase):
    def test_bounds(self):
        self.assertEqual(center("[20,30][100,110]"), (60, 70))
        for bad in ("", "[0,0][0,0]", "[10,10][2,2]"):
            with self.assertRaises(ValueError):
                center(bad)

    def test_exact_enabled_unique_target(self):
        root = ET.fromstring('<hierarchy><node text="Oggi" enabled="true" clickable="false"/>'
                             '<node content-desc="Oggi" enabled="true" clickable="true"/>'
                             '<node content-desc="Oggi" enabled="false" clickable="true"/></hierarchy>')
        self.assertEqual(find_node(root, "oggi", "content-desc", True).get("clickable"), "true")
        with self.assertRaises(ValueError):
            find_node(root, "Oggi", "text", True)
        with self.assertRaises(ValueError):
            find_node(root, "Og")
