"""Build the public demo of the Budget app: a copy of index.html with made-up people and data, nothing syncs.
   python3 tools/build_demo.py <out.html>"""
import re,sys,os
here=os.path.dirname(os.path.abspath(__file__));s=open(os.path.join(here,'..','index.html')).read()
# made-up people everywhere in the copy (code and words alike, so it still works)
for a,b in [(r'\bMatt\b','Sam'),(r'\bSev\b','Jo'),(r'\bUmay\b','Mia'),(r'\bLiz\b','Pat'),(r'\bMacDonald\b','Taylor'),(r'umay\|baby','mia|baby'),(r'\(matt\|sev\)','(sam|jo)')]:
    s=re.sub(a,b,s)
s=s.replace('__APP_BUILD__','0')
seed=open(os.path.join(here,'demo_seed.js')).read()
tag='''<a href="/budget/" id="demoTag" title="This is a demo with made-up money — tap to go back to the app page" style="margin-left:10px;background:#F2B24F;color:#17192B;font:700 12px system-ui,sans-serif;padding:4px 10px;border-radius:999px;text-decoration:none;align-self:center;white-space:nowrap">Demo</a>'''
# the seed must run before the app's own scripts
i=s.find('<script');s=s[:i]+'<script>'+seed+'</script>'+s[i:]
s=s.replace('<div class="brand"><img src="./icon.svg" alt="">Budget</div>','<div class="brand"><img src="./icon.svg" alt="">Budget</div>'+tag,1)
s=s.replace('<title>','<title>Demo · ',1)
s=s.replace('navigator.serviceWorker.register("./sw.js")','Promise.resolve()')   # no offline copy of the demo
s=re.sub(r'<link rel="manifest"[^>]*>','',s)
open(sys.argv[1],'w').write(s)
left=[w for w in ['Matt','Sev','Umay','Liz','MacDonald'] if re.search(r'\b'+w+r'\b',s)]
print('written',len(s),'names left:',left)
