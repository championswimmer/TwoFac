import sys; sys.path.insert(0, sys.argv[1])
from Xlib import X, display
d = display.Display(); r = d.screen().root
r.change_attributes(event_mask=X.SubstructureRedirectMask|X.SubstructureNotifyMask)
d.sync()
for w in r.query_tree().children:
    try: w.map()
    except Exception: pass
d.sync()
while True:
    e = d.next_event()
    if e.type == X.MapRequest: e.window.map()
    elif e.type == X.ConfigureRequest:
        e.window.configure(x=e.x,y=e.y,width=e.width,height=e.height); 
    d.sync()
