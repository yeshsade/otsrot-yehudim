import json,sys,io,datetime,pikepdf
from reportlab.pdfgen import canvas
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
pdfmetrics.registerFont(TTFont('H','/home/claude/otsrot-yehudim/android-reader-claude/android/reader/src/main/assets/fonts/NotoSansHebrew-Medium.ttf'))
ed,out,week,title=sys.argv[1:5]
d=json.load(open(f'/home/claude/maps/855-{ed}.json')); d['booklet']['week_start']=week
T={t['id']:t['label_he'] for t in d['topics']}; Dn={x['id']:x['label_he'] for x in d['days']}
W,H=467.7,680.3
b=io.BytesIO(); c=canvas.Canvas(b,pagesize=(W,H))
boxes={}
for k in d['checks']:
    if k.get('week_offset'): continue
    for p in k['pages']: boxes.setdefault(p,[]).append(k['field'])
rects={}
for k in d['checks']:
    if k.get('learning_rect') and not k.get('week_offset'): rects.setdefault(k['pages'][0],[]).append(k)
for p in d['pages']:
    n=p['page']; rs=rects.get(n,[]); lying=any(k['learning_rect'][2]>468 for k in rs) or p.get('topic_id') in ('gemara','mishnah_berurah') and False
    w,h=(H,W) if lying else (W,H); c.setPageSize((w,h))
    c.setFillColorRGB(.1,.1,.15); c.setFont('H',14); c.drawCentredString(w/2,h-26,(T.get(p.get('topic_id'),'')+' '+Dn.get(p.get('day_id'),''))[::-1])
    if not rs:
        c.setFillColorRGB(.75,.75,.8)
        for y in range(60,int(h)-40,12): c.rect(40,h-y,w-80,5,fill=1,stroke=0)
    for k in rs:
        l,t,r,bb=k['learning_rect']; col=k['column']
        c.setFillColorRGB(.35,.33,.42); y=t+3
        while y<bb-3: c.rect(l,h-y-5,r-l,5,fill=1,stroke=0); y+=10
        c.setFillColorRGB(.8,.2,.2); c.setFont('H',10); c.drawCentredString((l+r)/2,h-t-9,f'{col}')
        x=r+3 if col%2 else l-15
        c.acroForm.checkbox(name=k['field'],x=x,y=h-t-14,size=12)
    done={k['field'] for k in rs}
    for i,f in enumerate([f for f in boxes.get(n,[]) if f not in done]): c.acroForm.checkbox(name=f,x=12,y=h-100-i*22,size=14)
    c.showPage()
c.save()
pdf=pikepdf.open(b); pdf.attachments['otzarot-progress-map.v1.json']=pikepdf.AttachedFileSpec(pdf,json.dumps(d,ensure_ascii=False).encode()); pdf.save(out)
print(out,len(pdf.pages))
