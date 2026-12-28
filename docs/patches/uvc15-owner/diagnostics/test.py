import re,sys,pathlib,subprocess
source=pathlib.Path(sys.argv[1]).read_text()
def extract(name):
 m=re.search(r'(?m)^(?:static )?void '+name+r'\(',source);assert m,name
 a=m.start(); p=source.index('{',m.end()); depth=1;i=p+1
 while depth:
  depth += (source[i]=='{')-(source[i]=='}');i+=1
 return source[a:i]
out=pathlib.Path(__file__).parent
(out/'parser.inc').write_text('\n'.join(extract(n) for n in ['_uvc_discard_standard_mjpeg','_uvc_process_standard_mjpeg','_uvc_process_payload']))
subprocess.run(['clang','-std=c11','-g','-Wall','-Wextra','-fsanitize=address,undefined','-o',str(out/'test'),str(out/'test.c')],check=True)
subprocess.run([str(out/'test')],check=True)
