import sys,time; sys.path.insert(0,sys.argv[1])
from Xlib import X, display, XK
from Xlib.ext import xtest
d=display.Display()
def click(x,y):
    xtest.fake_input(d,X.MotionNotify,x=x,y=y); d.sync(); time.sleep(.2)
    xtest.fake_input(d,X.ButtonPress,1); xtest.fake_input(d,X.ButtonRelease,1); d.sync(); time.sleep(.5)
def typ(s):
    for c in s:
        k=d.keysym_to_keycode(ord(c)); sh=d.keycode_to_keysym(k,0)!=ord(c)  # any ASCII char
        if sh: xtest.fake_input(d,X.KeyPress,d.keysym_to_keycode(XK.XK_Shift_L))
        xtest.fake_input(d,X.KeyPress,k); xtest.fake_input(d,X.KeyRelease,k)
        if sh: xtest.fake_input(d,X.KeyRelease,d.keysym_to_keycode(XK.XK_Shift_L))
        d.sync(); time.sleep(.05)
for a in sys.argv[2:]:
    if a.startswith("c:"): x,y=a[2:].split(","); click(int(x),int(y))
    else: typ(a)
