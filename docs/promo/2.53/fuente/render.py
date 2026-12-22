import sys, asyncio
from playwright.async_api import async_playwright
from PIL import Image
jobs=[]
for n in range(1,6):
    for L in ('es','en'): jobs.append(('land',L,n))
    jobs.append(('port','es',n))
only=sys.argv[1:]
async def main():
    async with async_playwright() as p:
        b=await p.chromium.launch()
        for fmt,L,n in jobs:
            name=f'{fmt}-{L}-{n}'
            if only and name not in only: continue
            w,h,sc=(1600,900,1.25) if fmt=='land' else (1080,1350,4/3)
            pg=await b.new_page(viewport={'width':w,'height':h},device_scale_factor=sc)
            errs=[]; pg.on('pageerror',lambda e: errs.append(str(e)))
            await pg.goto(f'http://localhost:8766/promo.html?fmt={fmt}&lang={L}&n={n}')
            await pg.wait_for_load_state('networkidle'); await pg.wait_for_timeout(400)
            ov=await pg.evaluate('''()=>{const s=document.getElementById('s').getBoundingClientRect(),f=document.querySelector('.foot').getBoundingClientRect(),o=[];document.querySelectorAll('#c *').forEach(e=>{if(e.closest('.box,.phone,.cut,svg'))return;const r=e.getBoundingClientRect();if(r.right>s.right-26||r.left<26)o.push(['borde',e.className,e.textContent.slice(0,30)]);if(e.scrollWidth>e.clientWidth+1&&getComputedStyle(e).overflow!='visible')o.push(['corte',e.className]);if(!e.closest('.foot')&&r.height&&r.bottom>f.top&&r.top<f.bottom)o.push(['pie',e.className,e.textContent.slice(0,30)])});return o.slice(0,6)}''')
            errs+=ov
            png=f'/home/claude/promo/out/{name}.png'
            await pg.screenshot(path=png,clip={'x':0,'y':0,'width':w,'height':h})
            Image.open(png).convert('RGB').save(png.replace('.png','.jpg'),quality=92,optimize=True)
            await pg.close(); print(name, errs)
        await b.close()
asyncio.run(main())
