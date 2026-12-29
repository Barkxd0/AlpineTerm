"""Check dp inputs and icon bounds for density-independent chat buttons."""
from pathlib import Path
import re

src = (Path(__file__).resolve().parents[1] / 'src/dev/aiwolfie/alpineterm/ChatActivity.java').read_text()
calls = re.findall(r'iconBox\((R.drawable\.\w+|icons\[shortcut\]),[^,]+,[^,]+,([^,]+),([^,]+),',src)
assert len(calls)==src.count("iconBox(")-1
assert 'int iconPx = dp(Math.min(iconDp, boxDp));' in src
checked=0
for name, box, icon in calls:
    name=name.split(".")[-1]
    sizes = re.fullmatch(r'tablet\s*\?\s*(\d+)\s*:\s*(\d+)',icon.strip())
    tablet,phone = map(int,sizes.groups()) if sizes else (int(icon),int(icon))
    if name in ('chat_menu','chat_new') or name=='chat_palette' and int(box)==40:
        assert phone==24 and tablet>phone
    for density in (0.75,1,1.5,2,2.4,2.625,3,3.5,4):
        for size in (phone,tablet):
            pixels=int(size*density+0.5)
            assert 0 < pixels < int(int(box)*density+0.5), name
            checked+=1
print(checked,'phone and tablet icon bounds checked')

from xml.etree import ElementTree
vector=ElementTree.parse(Path(__file__).resolve().parents[1]/'res/drawable/ui_jump_latest.xml').getroot()
android='{http://schemas.android.com/apk/res/android}'
assert vector.get(android+'width')==vector.get(android+'height')=='22dp'
assert vector.get(android+'viewportWidth')==vector.get(android+'viewportHeight')=='24'
assert 'jump.setImageResource(R.drawable.ui_jump_latest)' in src
assert 'FrameLayout.LayoutParams(dp(48),dp(48),Gravity.BOTTOM|Gravity.END)' in src
assert 'jump.setPadding(dp(12),dp(12),dp(12),dp(12))' in src
assert 'jump.setContentDescription("Jump to latest message")' in src
print('Jump arrow vector, touch target, padding and accessibility label checked')
