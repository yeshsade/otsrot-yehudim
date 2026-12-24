import sys
from PIL import Image
out,*fs=sys.argv[1:]
ims=[]
for f in fs:
    try: i=Image.open(f).convert('RGB'); ims.append(i.resize((int(i.width*900/i.height),900)))
    except Exception as e: print(f,e)
w=sum(i.width+12 for i in ims); s=Image.new('RGB',(w,900),(120,120,120)); x=0
for i in ims: s.paste(i,(x,0)); x+=i.width+12
s.save(out,quality=88)
