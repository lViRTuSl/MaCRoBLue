# Sahte Android TV: eslesme 6467, kumanda 6466 (yerel deneme icin, bagimsiz Python uygulamasi)
import ssl,socket,threading,hashlib,datetime,sys,os,time
from cryptography import x509
from cryptography.x509.oid import NameOID
from cryptography.hazmat.primitives import hashes,serialization
from cryptography.hazmat.primitives.asymmetric import rsa
d=sys.argv[1]; k=rsa.generate_private_key(65537,2048); n=x509.Name([x509.NameAttribute(NameOID.COMMON_NAME,'faketv')])
c=x509.CertificateBuilder().subject_name(n).issuer_name(n).public_key(k.public_key()).serial_number(5).not_valid_before(datetime.datetime(2020,1,1)).not_valid_after(datetime.datetime(2040,1,1)).sign(k,hashes.SHA256())
open(d+'/s.pem','wb').write(k.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption())+c.public_bytes(serialization.Encoding.PEM))
paired=[1]
def vi(x):
    o=b''
    while x>127: o+=bytes([x&127|128]); x>>=7
    return o+bytes([x])
def I(f,v): return vi(f<<3)+vi(v)
def B(f,b): return vi(f<<3|2)+vi(len(b))+b
def rv(r):
    x=s=0
    while 1:
        b=r(1)
        if not b: raise EOFError
        x|=(b[0]&127)<<s; s+=7
        if b[0]<128: return x
def recv(s):
    def r(n):
        b=b''
        while len(b)<n:
            q=s.recv(n-len(b))
            if not q: raise EOFError
            b+=q
        return b
    return parse(r(rv(r)))
def parse(b):
    p=[0]; m={}
    def r(n): q=b[p[0]:p[0]+n]; p[0]+=n; return q
    while p[0]<len(b):
        t=rv(r); m.setdefault(t>>3,[]).append(rv(r) if t&7==0 else r(rv(r)))
    return m
LK=threading.Lock()
def send(s,b):
    with LK: s.sendall(vi(len(b))+b)
H=lambda x: bytes.fromhex(('0' if len('%x'%x)%2 else '')+'%x'%x)
def num(x): q=x.public_key().public_numbers(); return H(q.n)+H(q.e)
def ctx(anon):
    x=ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); x.load_cert_chain(d+'/s.pem'); x.verify_mode=ssl.CERT_REQUIRED
    if os.environ.get('TLS12'): x.maximum_version=ssl.TLSVersion.TLSv1_2
    return x
def peer(raw,port):
    # Her istemci sertifikasini kabul icin: sertifika dosyadan (istemci yazar) guvenilir listeye eklenir
    x=ctx(0); x.load_verify_locations(d+'/client.pem' if port=='pair' or paired else d+'/s.pem')
    s=x.wrap_socket(raw,server_side=True); return s,x509.load_der_x509_certificate(s.getpeercert(True))
def pair(raw):
    s,cc=peer(raw,'pair'); ok=I(1,2)+I(2,200)
    m=recv(s); assert parse(m[10][0])[1][0]==b'atvremote'; send(s,ok+B(11,B(1,b'tv')))
    m=recv(s); o=parse(m[20][0]); assert o[3]==[1] and parse(o[1][0])=={1:[3],2:[6]}; send(s,ok+B(20,B(2,I(1,3)+I(2,6))+I(3,2)))
    m=recv(s); assert parse(m[30][0])[2]==[1]
    nonce=os.urandom(2); h=hashlib.sha256(num(cc)+num(c)+nonce).digest()
    open(d+'/code','w').write((h[:1]+nonce).hex()); send(s,ok+B(31,b''))
    m=recv(s); good=parse(m[40][0])[1][0]==h; print('PAIR',good,flush=True)
    send(s,ok+B(41,B(1,h)) if good else I(1,2)+I(2,402)); paired.append(1)
def remote(raw):
    try: s,cc=peer(raw,'remote')
    except ssl.SSLError as e: print('REJECT',flush=True); return
    send(s,B(1,I(1,639)+B(2,B(1,b'TV'))))
    m=recv(s); print('CONFIG',parse(m[1][0])[1],flush=True); send(s,B(2,b''))
    m=recv(s); print('ACTIVE',parse(m[2][0]),flush=True); send(s,B(40,I(1,1)))
    def ping():
        try:
            while 1: send(s,B(8,I(1,300))); time.sleep(5)
        except Exception: pass
    threading.Thread(target=ping,daemon=True).start()
    send(s,B(20,B(1,I(1,7))+B(2,I(1,9))))
    while 1:
        try: m=recv(s)
        except EOFError: print('BYE',flush=True); return
        if 10 in m: print('KEY',parse(m[10][0]),flush=True)
        if 21 in m: q=parse(m[21][0]); print('TEXT',q[1],q[2],parse(parse(q[3][0])[2][0])[3][0].decode(),flush=True)
def serve(port,f):
    l=socket.socket(); l.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); l.bind(('127.0.0.1',port)); l.listen()
    while 1: threading.Thread(target=f,args=(l.accept()[0],),daemon=True).start()
threading.Thread(target=serve,args=(6467,pair),daemon=True).start(); serve(6466,remote)
