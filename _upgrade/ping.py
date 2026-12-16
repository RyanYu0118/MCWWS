import socket,json,struct
def vi(n):
 return bytes([n]) if n<128 else bytes([128|(n&127)])+vi(n>>7)
def num():
 n=0
 for i in range(5):
  b=f.read(1)[0];n|=(b&127)<<(7*i)
  if b<128:return n
s=socket.create_connection(('127.0.0.1',25565),8)
f=s.makefile('rb')
b=b'\0'+vi(773)+b'\x09localhost'+struct.pack('>H',25565)+b'\x01'
s.sendall(vi(len(b))+b+b'\x01\x00')
num();assert num()==0
j=json.loads(f.read(num()));print(j['version'],j['players']['online'])
