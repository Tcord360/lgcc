import ctypes,glob,re,subprocess
c=subprocess.run("find / -name 'libicui18n.so*' -not -path '/proc/*' 2>/dev/null",shell=True,capture_output=True,text=True).stdout.split()
print(c)
for path in c[:1]:
    v=re.search(r'so\.(\d+)',path); v=v.group(1)
    d=path.rsplit('/',1)[0]
    for n in ('icudata','icuuc'): ctypes.CDLL(glob.glob(f'{d}/lib{n}.so.{v}*')[0],ctypes.RTLD_GLOBAL)
    l=ctypes.CDLL(path); f=getattr(l,f'uregex_openC_{v}'); f.restype=ctypes.c_void_p
    bad=0
    for file in glob.glob('app/src/com/glasscenter/app/*.java'):
        for m in re.finditer(r'\.(?:replaceAll|replaceFirst|split|matches|compile)\(\s*"((?:[^"\\]|\\.)*)"',open(file).read()):
            p=m.group(1).replace('\\','\\'); e=ctypes.c_int(0); f(p.encode(),0,None,ctypes.byref(e))
            print('REJECTED' if e.value>0 else 'pattern ok',file.rsplit('/',1)[1],p); bad+=e.value>0
    raise SystemExit(bad)
