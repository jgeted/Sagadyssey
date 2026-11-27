from pathlib import Path
import hashlib
import html
import re
from markdown_it import MarkdownIt

ROOT = Path(__file__).resolve().parent
SOURCE = ROOT / 'implementation-plan-20261112.md'
OUTPUT = ROOT / 'Sagadyssey_NPC语言与社会生活实施计划_阅读版.html'
raw = SOURCE.read_text(encoding='utf-8')
md = MarkdownIt('commonmark', {'html': False}).enable('table')

def render(text):
    result = md.render(text)
    def table(match):
        value = match[0]
        labels = re.findall(r'<th>(.*?)</th>', value, re.S)
        labels = [html.escape(html.unescape(re.sub('<[^>]+>', '', x)), quote=True) for x in labels]
        def row(match):
            cells = iter(labels)
            return re.sub(r'<td>', lambda _: '<td data-label="' + next(cells, '') + '">', match[0])
        value = re.sub(r'<tr>.*?</tr>', row, value, flags=re.S)
        return '<div class="table-wrap" tabindex="0" aria-label="可横向滚动的表格">' + value + '</div>'
    return re.sub(r'<table>.*?</table>', table, result, flags=re.S)

pieces = re.split(r'^## (\d{2}) (.+)$', raw, flags=re.M)
intro = render(pieces[0].split('\n', 1)[1])
nav = []
sections = []
for i in range(1, len(pieces), 3):
    number, title, body = pieces[i:i+3]
    nav.append(f'<a href="#s{number}"><span>{number}</span>{html.escape(title)}</a>')
    sections.append(f'<section id="s{number}" class="chapter"><div class="eyebrow">实施计划 / {number}</div><h2>{html.escape(title)}</h2>{render(body)}</section>')

template = '''<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Sagadyssey · NPC语言与社会生活实施计划</title>
<meta name="description" content="Minecraft 1.21.11 下的 NPC 语言与社会生活实施计划：现有基础、分阶段任务、依赖、24项设计验收与12项补充验收。">
<style>
:root{--bg:#f2f1eb;--paper:#fffefa;--ink:#23342e;--muted:#64746b;--line:#dce1d7;--accent:#365f46;--wash:#edf2e9;--font:17px;color-scheme:light}
*{box-sizing:border-box}html{scroll-behavior:smooth;scroll-padding-top:90px}body{margin:0;background:var(--bg);color:var(--ink);font-family:"Segoe UI","Microsoft YaHei",sans-serif;font-size:var(--font);line-height:1.85}
a{color:var(--accent);text-decoration-thickness:1px;text-underline-offset:3px}button,input{font:inherit}button{cursor:pointer}button:focus-visible,a:focus-visible,input:focus-visible{outline:3px solid #b89036;outline-offset:3px}.skip{position:absolute;left:10px;top:-90px;background:white;padding:10px;z-index:10}.skip:focus{top:10px}
aside{position:fixed;inset:0 auto 0 0;width:276px;background:#e8ede3;border-right:1px solid var(--line);padding:27px 18px;overflow-y:auto}.brand{font-size:12px;letter-spacing:2px;color:var(--muted)}aside h1{font-size:19px;line-height:1.5;margin:9px 8px 19px}.baseline{font-size:12px;padding:8px 10px;background:#dce6d6;color:#35583f;border-radius:5px;margin-bottom:18px}nav a{display:flex;gap:10px;padding:7px 9px;border-radius:5px;text-decoration:none;font-size:13px;line-height:1.6}nav a:hover,nav a.active{background:var(--paper);color:#1c4c2e}nav span{font-size:11px;color:var(--muted);min-width:20px;padding-top:2px}.aside-note{font-size:12px;color:var(--muted);margin:24px 9px}
.page{margin-left:276px}.toolbar{position:sticky;top:0;z-index:3;display:flex;align-items:center;gap:8px;padding:11px 28px;background:rgba(242,241,235,.97);border-bottom:1px solid var(--line)}.toolbar input{width:min(410px,55%);font-size:14px;padding:9px 12px;border:1px solid var(--line);border-radius:6px;background:var(--paper);color:var(--ink)}.toolbar button{border:1px solid var(--line);border-radius:5px;padding:8px 11px;background:var(--paper);color:var(--ink);font-size:13px}.toolbar button:hover{background:var(--wash)}.toolbar .spacer{flex:1}#result{font-size:12px;color:var(--muted)}
main{max-width:1110px;padding:36px 46px 70px;margin:auto}.hero{padding:38px 39px;background:#294e3a;color:#f6f6ed;border-radius:12px}.hero .eyebrow{color:#c6d9bb}.hero h1{font-family:"Microsoft YaHei",sans-serif;font-size:36px;font-weight:600;line-height:1.35;margin:13px 0 19px;letter-spacing:.2px}.hero p{color:#e2e9dd;margin:0;max-width:740px;font-size:16px}.chips{display:flex;flex-wrap:wrap;gap:8px;margin-top:24px}.chips span{padding:5px 10px;background:rgba(255,255,255,.1);border:1px solid #668367;border-radius:4px;font-size:12px}.goal{margin:21px 0 28px;border:1px solid #ccdac4;border-left:4px solid #6c8b56;border-radius:6px;padding:20px 24px;background:var(--wash)}.goal strong{display:block;font-size:18px;margin-bottom:6px}.goal p{margin:0;font-size:15px}.routes{display:flex;flex-wrap:wrap;gap:9px;margin-top:13px}.routes a{font-size:13px;padding:6px 11px;background:var(--paper);border:1px solid var(--line);border-radius:4px;text-decoration:none}
.metadata{font-size:13px;color:var(--muted);padding:15px 20px;border:1px solid var(--line);border-radius:7px;margin-bottom:28px;background:var(--paper)}.metadata summary{cursor:pointer;color:var(--accent);font-weight:600}.metadata ul{padding-left:20px}.metadata blockquote{display:none}.chapter{background:var(--paper);border:1px solid var(--line);border-radius:9px;padding:34px 35px;margin-bottom:23px;overflow-wrap:anywhere}.eyebrow{font-size:11px;letter-spacing:1.4px;color:var(--muted)}h2{font-size:27px;line-height:1.45;font-weight:650;margin:6px 0 23px}h3{font-size:19px;line-height:1.5;margin:30px 0 12px;color:#36583f}p{margin:12px 0}li{margin:6px 0}ul,ol{padding-left:25px}strong{font-weight:650}code{background:#edf0e8;padding:2px 5px;border-radius:3px;font-size:.84em;overflow-wrap:anywhere}pre{padding:18px;background:#edf0e8;border:1px solid var(--line);border-radius:5px;overflow-x:auto;line-height:1.6}pre code{padding:0;font-size:13px;white-space:pre}blockquote{margin:18px 0;padding:4px 18px;border-left:3px solid #96aa7d;background:var(--wash)}.table-wrap{overflow-x:auto;margin:20px 0;border:1px solid var(--line);border-radius:6px}table{border-collapse:collapse;width:100%;font-size:14px;line-height:1.75}th{background:var(--wash);text-align:left;font-weight:600;color:#35513d}th,td{padding:13px 14px;border-bottom:1px solid var(--line);vertical-align:top;min-width:95px}td:first-child{font-weight:550}tbody tr:nth-child(even){background:#fafbf6}tbody tr:last-child td{border-bottom:0}.empty{padding:40px;text-align:center;border:1px dashed var(--line);border-radius:8px;color:var(--muted)}[hidden]{display:none!important}footer{color:var(--muted);font-size:12px;padding:12px 4px;display:flex;flex-wrap:wrap;justify-content:space-between;gap:12px}footer a{font-size:12px}.mobile-nav{display:none}
@media(max-width:1150px){aside{width:238px}.page{margin-left:238px}main{padding:25px}.chapter{padding:28px}.toolbar{padding:11px 25px}.hero{padding:30px}.hero h1{font-size:31px}}
@media(max-width:800px){aside{position:static;width:100%;height:auto;padding:18px 21px;border-right:0;border-bottom:1px solid var(--line)}aside h1{margin:6px 0 12px;font-size:20px}aside .brand{margin:0}aside nav{display:none}aside.open nav{display:block;columns:2}aside .aside-note{display:none}.baseline{display:inline-block;margin:0 9px 0 0}.mobile-nav{display:inline-block;background:var(--paper);color:var(--accent);border:1px solid var(--line);border-radius:4px;padding:6px 11px;font-size:12px}.page{margin:0}.toolbar{padding:10px 16px;flex-wrap:wrap}.toolbar input{flex:1;width:100px;min-width:100px}.toolbar .spacer{display:none}#result{display:none}main{padding:20px 14px}.hero{padding:27px 23px}.hero h1{font-size:29px}.hero p{font-size:15px}.chapter{padding:25px 20px}h2{font-size:24px}h3{font-size:18px}.goal{padding:17px 20px}.table-wrap{overflow:visible;border:0}table,tbody,tr{display:block}thead{display:none}tr{border:1px solid var(--line);border-radius:5px;margin:12px 0;padding:9px 12px}td{display:grid;grid-template-columns:76px minmax(0,1fr);gap:10px;border:0;min-width:0;padding:6px 0;font-size:13px}td:before{content:attr(data-label);color:var(--muted);font-size:11px;font-weight:500}td:first-child{font-weight:650}pre{margin-left:-5px;margin-right:-5px;padding:12px}.metadata{font-size:12px}.chips{gap:5px}.chips span{font-size:11px}}
@media(prefers-reduced-motion:reduce){html{scroll-behavior:auto}}
@media print{aside,.toolbar,.routes,.metadata,footer,.skip,.empty{display:none!important}.page{margin:0}main{padding:0;max-width:none}body{background:white;font-size:10.5pt;color:#111}.hero{background:white;color:#111;border:0;padding:0}.hero .eyebrow,.hero p{color:#444}.hero h1{font-size:27pt}.chips span{border:1px solid #aaa;color:#333;background:white}.goal{background:white;margin:20px 0}.chapter,.chapter[hidden]{display:block!important;border:0;border-radius:0;margin:0;padding:20px 0;break-before:page}.chapter h2{font-size:21pt}h3{break-after:avoid}table{font-size:9pt}th,td{padding:8px;min-width:0}.table-wrap{overflow:visible}tr{break-inside:avoid}pre{white-space:pre-wrap}pre code{white-space:pre-wrap;font-size:9pt}.chips{margin-top:12px}@page{size:A4;margin:17mm}}
</style>
</head>
<body>
<a class="skip" href="#main">跳到正文</a>
<aside id="sidebar"><div class="brand">SAGADYSSEY / DEVELOPMENT</div><h1>NPC语言与社会生活<br>实施计划</h1><div class="baseline">Minecraft 1.21.11 · v0.1</div><button class="mobile-nav" id="menu" aria-expanded="false" aria-controls="toc">展开目录</button><nav id="toc" aria-label="章节目录">@@NAV@@</nav><p class="aside-note">先读路线图，再按批次执行。<br>所有任务与新增验收均为待实施。</p></aside>
<div class="page"><div class="toolbar"><input id="search" type="search" placeholder="搜索章节，例如：借还、P1、A20" aria-label="搜索全文"><button id="clear">清除</button><span id="result" role="status" aria-live="polite">15个章节</span><span class="spacer"></span><button id="smaller" aria-label="缩小字号">A−</button><button id="larger" aria-label="增大字号">A＋</button><button id="print">打印</button></div>
<main id="main"><header class="hero"><div class="eyebrow">实施计划 / 2026.11.12</div><h1>让NPC有话可说，<br>也让说过的话有后续。</h1><p>以现有家庭、工作、知识和产权系统为基础，逐步接通连续对话、自主求助、真实履约与公共生活。</p><div class="chips"><span>5个阶段</span><span>7批核心开发安排</span><span>24项设计验收</span><span>12项补充验收</span></div></header>
<div class="goal"><strong>第一项完整交付：一个16人的生活闭环</strong><p>玩家能连续问事；居民能主动协商粮食借还，完成实际交付与偿还，并在之后的谈话中记住这段经历。</p><div class="routes"><a href="#s01">先看路线图</a><a href="#s06">第一版对话</a><a href="#s07">自主互助闭环</a><a href="#s13">如何验收</a><a href="implementation-plan-20261112.md" download>下载Markdown</a></div></div>
<details class="metadata"><summary>依据、工作目录与执行范围</summary>@@INTRO@@</details>
<div id="empty" class="empty" hidden>没有匹配的章节。请试试“会话”“信用”或“A20”。</div>
@@SECTIONS@@
<footer><span>离线阅读版 · 内容来自同目录Markdown · @@SHA@@</span><a href="../../../../../Sagadyssey_NPC语言与中世纪社会生活_阅读版.html">查看原设计阅读版</a></footer>
</main></div>
<script>
const chapters=[...document.querySelectorAll('.chapter')], links=[...document.querySelectorAll('#toc a')];
const search=document.querySelector('#search'), result=document.querySelector('#result');
function filter(){const q=search.value.trim().toLocaleLowerCase();let shown=0;for(const c of chapters){const yes=!q||c.textContent.toLocaleLowerCase().includes(q);c.hidden=!yes;shown+=yes;}result.textContent=q?`匹配 ${shown} / ${chapters.length} 章`:`${chapters.length}个章节`;document.querySelector('#empty').hidden=shown>0;}
search.addEventListener('input',filter);document.querySelector('#clear').onclick=()=>{search.value='';filter();search.focus();};
document.querySelector('#print').onclick=()=>window.print();
let font=17;document.querySelector('#smaller').onclick=()=>{font=Math.max(15,font-1);document.documentElement.style.setProperty('--font',font+'px');};document.querySelector('#larger').onclick=()=>{font=Math.min(22,font+1);document.documentElement.style.setProperty('--font',font+'px');};
const side=document.querySelector('#sidebar'),menu=document.querySelector('#menu');menu.onclick=()=>{const opened=side.classList.toggle('open');menu.setAttribute('aria-expanded',String(opened));menu.textContent=opened?'收起目录':'展开目录';};
for(const a of document.querySelectorAll('a[href^="#s"]'))a.addEventListener('click',()=>{if(search.value){search.value='';filter();}side.classList.remove('open');menu.setAttribute('aria-expanded','false');menu.textContent='展开目录';});
const obs=new IntersectionObserver(entries=>{for(const e of entries){if(e.isIntersecting){for(const a of links)a.classList.toggle('active',a.hash==='#'+e.target.id);}}},{rootMargin:'-10% 0px -70% 0px'});chapters.forEach(c=>obs.observe(c));filter();
</script>
</body></html>'''
output = template.replace('@@NAV@@', ''.join(nav)).replace('@@INTRO@@', intro).replace('@@SECTIONS@@', '\n'.join(sections)).replace('@@SHA@@', hashlib.sha256(SOURCE.read_bytes()).hexdigest()[:12])
assert not re.search(r'@@[A-Z]+@@', output)
OUTPUT.write_text(output, encoding='utf-8')
print(f'Created {OUTPUT.name}: {len(sections)} chapters, {OUTPUT.stat().st_size} bytes')
