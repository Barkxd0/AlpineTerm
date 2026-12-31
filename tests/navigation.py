"""Check shared navigation wiring and chat defaults across native screens."""
from pathlib import Path
import xml.etree.ElementTree as ET

src = Path('src/dev/aiwolfie/alpineterm')
screens = ['Files','GlobalContext','McpServers','OpenCodePatch','OpenCodeWeb',
           'ReaSettings','Settings','Store','VScreen','Workspace']
for screen in screens:
    code=(src/(screen+'Activity.java')).read_text()
    assert code.count('Controls.addBack(this,')==1,screen
controls=(src/'Controls.java').read_text()
assert 'owner.onBackPressed()' in controls
assert 'ScaleType.CENTER' in controls
assert 'bar.addView(back,dp(back,48),dp(back,48))' in controls
arrow=ET.parse('res/drawable/ui_back.xml').getroot()
ns='{http://schemas.android.com/apk/res/android}'
assert arrow.get(ns+'width')==arrow.get(ns+'height')=='22dp'
assert arrow.get(ns+'autoMirrored')=='true'
global_ui=(src/'GlobalContextActivity.java').read_text()
assert 'root.addView(header,-1,-2)' in global_ui
assert 'actions.addView(controls,-1,-2)' in global_ui
chat=(src/'ChatActivity.java').read_text()
assert 'DEFAULT_MARGIN=0' in chat and '{"Narrow","Standard","Wide"}' in chat
assert 'prefs.getInt("chatWidth",DEFAULT_MARGIN)' in chat
assert 'initial={DEFAULT_MARGIN,1,1}' in chat
assert 'prefs.getInt(keys[i],initial[i])' in chat
assert 'menus[i].setSelection(initial[i])' in chat
print('Ten toolbar bindings, shared arrow, Global Context layout and Narrow defaults checked')
