"""Builds the app's vector icons from Phosphor (MIT licence)."""
import re,os
A='tools/ph/package/assets/'; O='app/res/drawable/ic_%s.xml'
F=dict(music_note='music-notes',cast='screencast',fast_rewind='rewind',fast_forward='fast-forward',play_arrow='play',pause='pause',light_mode='sun',volume_up='speaker-high',volume_off='speaker-slash',notifications='bell',vibration='vibrate',notifications_off='bell-slash',flashlight_on='flashlight',bedtime='moon',photo_camera='camera',calculate='calculator',qr_code_scanner='qr-code',filter_none='monitor-arrow-up',flight='airplane',timer='timer',contrast='circle-half',near_me='navigation-arrow',lock='lock-simple',bolt='lightning',signal_cellular_alt='cell-signal-full',settings='gear-six',alarm='alarm',snooze='bell-z',
 waves='drop',nfc='contactless-payment',eye='eye',aod='clock',autob='sun-dim',hourglass='hourglass-medium',coffee='coffee',record='record',share='share-network',dim='moon-stars',speaker='speaker-hifi',modes='magic-wand',mic='microphone',notes='note-pencil',wallet='wallet',calendar='calendar-dots',recents='cards-three')
B=dict(search='magnifying-glass',wifi='wifi-high',cell_tower='arrows-down-up',link='broadcast',sync='arrows-clockwise',bluetooth='bluetooth',screenshot_region='frame-corners',tune='sliders-horizontal',close='x',power='power',remove='minus',add='plus',open='arrow-square-out',expand='arrows-out-simple',done='check')
def d(n,w): return ' '.join(re.findall(r' d="([^"]+)"',open(f'{A}{w}/{n}-{w}.svg').read()))
def path(x): return f'<path android:fillColor="#FFFFFFFF" android:pathData="{x}"/>'
def out(k,body): open(O%k,'w').write(f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="256" android:viewportHeight="256">{body}</vector>')
for k,v in F.items(): out(k,path(d(v,'fill')))
for k,v in B.items(): out(k,path(d(v,'bold')))
g='<group android:scaleX="0.40" android:scaleY="0.40" android:translateX="76" android:translateY="74">'
out('rotation_lock',path(d('arrow-clockwise','bold'))+g+path(d('lock-simple','fill'))+'</group>')
