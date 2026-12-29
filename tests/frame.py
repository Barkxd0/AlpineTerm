"""Run under a disposable PRoot wrapper with /tmp at ROOT/tmp."""
import sys, socket, re, subprocess, struct, pathlib, time
base=pathlib.Path(sys.argv[1])
args=sys.argv[2:]
mouse=args[0]=='--mouse'
if mouse:args=args[1:]
p=subprocess.Popen([str(base/'run'),*args],stdout=subprocess.PIPE,stderr=subprocess.PIPE)
title=b''
while not title.endswith(b'\x07'):
    ch=p.stdout.read(1)
    if not ch: raise RuntimeError(title)
    title+=ch
print(title,flush=True)
sid=re.search(rb'alpine[.](?:display|audio)[.]([0-9a-f]{16})',title)[1].decode()
sock=socket.socket(socket.AF_UNIX)
sock.settimeout(12)
sock.connect(str(base/'root/tmp'/('alp-'+sid)))
if b"alpine.audio." in title:
    import threading
    audio=socket.socket(socket.AF_UNIX)
    for _ in range(100):
        try:
            audio.connect(str(base/'root/tmp'/('alp-'+sid+'.pcm')))
            break
        except OSError: time.sleep(.01)
    data=bytearray()
    def playback():
        while chunk:=audio.recv(1920):
            data.extend(chunk)
            time.sleep(len(chunk)/192000)
    reader=threading.Thread(target=playback,daemon=True)
    reader.start()
w,h=struct.unpack('<ii',sock.recv(8,socket.MSG_WAITALL))
assert w<0
w=-w
stream=sock.makefile("rb")
frame=bytearray(w*h*4)
def read():
    x,y,rw,rh=struct.unpack('<iiii',stream.read(16))
    assert 0<=x<w and 0<=y<h and 0<rw<=w-x and 0<rh<=h-y
    b=stream.read(rw*rh*4)
    assert len(b)==rw*rh*4
    for i in range(rh):
        pos=((y+i)*w+x)*4
        frame[pos:pos+rw*4]=b[i*rw*4:(i+1)*rw*4]
    print("update",x,y,rw,rh,len(b),flush=True)
    return frame
while read()[(80*w+80)*4+2]!=200:pass
if mouse:
    for kind in (8,9,6,7):sock.sendall(struct.pack('<iii',kind,80,80))
else:
    for kind in (1,3):sock.sendall(struct.pack('<iii',kind,80,80))
while read()[(80*w+80)*4+1]!=230:pass
stream.close();sock.close()
errors=p.communicate(timeout=10)[1]
print(errors.decode(),flush=True)
assert p.returncode==0
if mouse:
    assert b"button 3" in errors and b"Wheel 1" in errors and b"Wheel -1" in errors

if b"alpine.audio." in title:
    reader.join(2)
    print("PCM bytes",len(data))
    samples=memoryview(data).cast('h')
    assert len(data)>30000 and max(samples)>1000 and samples[::2]==samples[1::2]
