import pathlib
import unittest
from html.parser import HTMLParser
from xml.etree import ElementTree

ROOT = pathlib.Path(__file__).resolve().parents[1]
URL = "https://pages.jongan.com/pocketroar-wired/"

class PolicyParser(HTMLParser):
    def __init__(self):
        super().__init__()
        self.links = []
        self.unsafe = []
    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag in {"script", "iframe", "form", "img", "object", "embed", "link"}:
            self.unsafe.append(tag)
        if any(k.startswith("on") or k in {"src", "srcset"} for k in attrs):
            self.unsafe.append(tag)
        if tag == "a":
            self.links.append(attrs.get("href"))

class PrivacyPolicyTest(unittest.TestCase):
    def test_policy_only_static_site(self):
        folder = ROOT / "site/privacy"
        self.assertEqual(["index.html"], sorted(x.name for x in folder.iterdir()))
        html = (folder / "index.html").read_text()
        page = PolicyParser()
        page.feed(html)
        self.assertEqual([], page.unsafe)
        self.assertEqual(["https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement",
                          "mailto:jongprofile@gmail.com"], page.links)
        for text in ("PocketRoar Wired Privacy Policy", "Jon Gan", "camera and microphone",
                     "Android Keystore", "RTMPS", "Forget", "GitHub Pages"):
            self.assertIn(text, html)

    def test_app_links_exact_policy(self):
        resources = ROOT / "app/src/main/res/values/privacy_strings.xml"
        actual = ElementTree.parse(resources).find("./string[@name='privacy_policy_url']")
        self.assertIsNotNone(actual)
        self.assertEqual(URL, actual.text)
        activity = (ROOT / "app/src/main/java/com/pocketroar/wired/MainActivity.java").read_text()
        self.assertIn("Uri.parse(getString(R.string.privacy_policy_url))", activity)
        self.assertIn("R.id.privacy_policy", activity)

    def test_actual_overlay_and_stream_consent_copy_matches_policy(self):
        resources = ElementTree.parse(ROOT / "app/src/main/res/values/privacy_strings.xml")
        activity = (ROOT / "app/src/main/java/com/pocketroar/wired/MainActivity.java").read_text()
        graphic = resources.find("./string[@name='graphic_ready_disclosure']").text
        start = resources.find("./string[@name='broadcast_privacy_confirmation']").text
        self.assertNotIn("stays on this phone",activity)
        self.assertIn("getString(R.string.graphic_ready_disclosure)",activity)
        self.assertIn("getString(R.string.broadcast_privacy_confirmation)",activity)
        self.assertIn("outgoing video",graphic)
        for term in ("live video","microphone audio","selected graphic","stream key","chosen destination","public","retain"):
            self.assertIn(term,start)
        self.assertIn('.setPositiveButton("Start broadcast"',activity)
        self.assertIn('.setNegativeButton("Cancel"',activity)
