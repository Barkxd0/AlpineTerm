"""Guard the manifest routing that lets Android resume a minimized chat."""
from pathlib import Path
from xml.etree import ElementTree

ns = "{http://schemas.android.com/apk/res/android}"
manifest = ElementTree.parse(Path(__file__).resolve().parents[1] / "AndroidManifest.xml")
activities = manifest.findall("./application/activity")
def targets(action):
    return [a for a in activities if any(node.get(ns+"name") == "android.intent.action."+action
            for node in a.findall("./intent-filter/action"))]

launcher, = targets("MAIN")
assert launcher.get(ns+"name") == ".MainActivity"
assert launcher.get(ns+"launchMode") == "singleTop"
assert launcher.get(ns+"alwaysRetainTaskState") == "true"
assert launcher.find("./intent-filter/category").get(ns+"name") == "android.intent.category.LAUNCHER"
for action in ("SEND", "SEND_MULTIPLE"):
    share, = targets(action)
    assert share.get(ns+"name") == ".ShareActivity"
    assert share.get(ns+"noHistory") == "true"
print("Launcher and image share manifest checks passed")
