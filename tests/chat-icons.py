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
        assert tablet>phone
    phone=int(phone*.82+.5)
    assert 13<=phone<=20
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
assert 'int jumpInset=dp(tablet?12:15);' in src
assert 'jump.setContentDescription("Jump to latest message")' in src
print('Jump arrow vector, touch target, padding and accessibility label checked')

# Both phone and tablet layouts share the same two pinned, centered actions.
toolbar=src[src.index('LinearLayout toolbar=box(false);'):src.index('dock.addView(toolbar,-1,-2);')]
assert 'toolbar.setGravity(Gravity.CENTER_VERTICAL)' in toolbar
assert 'toolbar.setBaselineAligned(false)' in toolbar
assert 'toolbar.addView(tools,flex())' in toolbar
assert 'if(tablet)' not in toolbar and 'if(!tablet)' not in toolbar
for icon, label, method in [('terminal_status','Terminal','terminal'),('chat_settings','Settings','settings')]:
    assert f'toolbar.addView(iconBox(R.drawable.{icon},INK,"{label}",40,20,0,0,this::{method}),dp(40),dp(40))' in toolbar
assert 'new FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER)' in src
print('Terminal and Settings share centered icon bounds and pinned toolbar placement')

assert src.index('dock.addView(toolbar,-1,-2);') < src.index('dock.addView(composer,-1,-2);')
assert 'composer.addView(toolbar' not in src
for button in ('mode','promptBtn','thinkBtn'):
    assert 'options.addView('+button in src
print('Chat controls are above the composer on both screen sizes')

assert 'if(PhoneUi.phone(this)) iconDp=Math.round(iconDp*.82f);' in src
frame=src[src.index('private LinearLayout codeFrame'):src.index('private void addReplyCodeBlock')]
assert re.findall(r'iconBox\(R.drawable.(\w+)',frame)==['chat_play','chat_fullscreen','ui_copy']
assert frame.count('40,20,0,0,')==3
assert 'CodeWindow.show(' in frame and 'CodeWindow.save(' not in src
assert 'promptBtn.setMaxWidth' not in src
for name in ('chat_play','chat_fullscreen'):
    icon=ElementTree.parse(Path(__file__).resolve().parents[1]/('res/drawable/'+name+'.xml')).getroot()
    assert icon.tag=='vector' and icon.find('path').get(android+'pathData')
print('Play, fullscreen and copy share 16dp phone glyphs in 40dp controls')

runner=(Path(__file__).resolve().parents[1]/'src/dev/aiwolfie/alpineterm/CodeWindow.java').read_text()
assert 'CodeWindow.show(this,dir,lang,content.get(),palette)' in frame
assert 'SOFT_INPUT_ADJUST_RESIZE' in runner and 'WindowManager.LayoutParams.WRAP_CONTENT' in runner
assert 'editor.setGravity(Gravity.TOP|Gravity.START)' in runner
assert 'panel.addView(body,new LinearLayout.LayoutParams(-1,-2,1))' in runner
assert runner.index('panel.addView(body') < runner.index('panel.addView(row')
assert runner.count('new LinearLayout.LayoutParams(0,dp(48),1)')==2
assert 'output.setVisibility(View.GONE)' in runner and 'output.setVisibility(View.VISIBLE)' in runner
assert '.setPositiveButton("Run",(d,i)->execute(source))' in runner
assert 'process.waitFor(60,TimeUnit.SECONDS)' in runner
assert 'status.removeCallbacks(tick);stop()' in runner
print('Run panel structure, action sizes, confirmation and timeout checked')

menu=src[src.index('    private void settings()'):src.index('    private void chooseVariant()')]
settings=(Path(__file__).resolve().parents[1]/'src/dev/aiwolfie/alpineterm/SettingsActivity.java').read_text()
assert 'GlobalContextActivity.open' not in src
assert settings.count('GlobalContextActivity.open(this)')==1
assert re.findall(r'settingsGroup\(sheet,"([^"]+)"',menu)==['Shortcuts','Appearance','App & service']
icons=re.findall(r'settingsRow\(\w+,d,R.drawable.(\w+)',menu)
assert len(icons)==len(set(icons))==11
assert 'panel.addView(header' in menu and 'scrollArea.addView(sheet' in menu
print('Chat menu has eleven distinct icons, three groups and a fixed header. Global Context is in Alpine settings only.')

# The full output list must receive the remaining height after both control bars.
viewer = src.split('private void showFullOutputPanel(', 1)[1].split('private static String makePreview', 1)[0]
assert 'screenHeightDp' not in viewer and 'screenWidthDp' not in viewer
assert 'LinearLayout panel = box(true)' in viewer
assert viewer.index('panel.addView(header') < viewer.index('panel.addView(codeFrame, area)') < viewer.index('panel.addView(bottom')
assert 'area = new LinearLayout.LayoutParams(-1, 0, 1)' in viewer
# An unconstrained View inside the footer takes the entire AT_MOST height.
# Only horizontal expansion is valid here, even in portrait.
assert 'bottom.addView(new Space(this), new LinearLayout.LayoutParams(0, 0, 1))' in viewer
assert 'bottom.addView(new View(' not in viewer
assert 'listing.setSelectionFromTop(' in viewer and 'substring(0, 4000)' not in viewer
assert 'copyToClipboard("output", source)' in viewer
print('Full output layout, wrap position and full copy checked')
