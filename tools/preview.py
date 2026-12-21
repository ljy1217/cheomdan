import os
os.chdir(os.path.dirname(os.path.abspath(__file__)))
s=open('../app/src/main/assets/ui.html').read()
def r(a,b,n=1):
    global s
    assert s.count(a)>=1,a[:60]; s=s.replace(a,b) if n==0 else s.replace(a,b,n)
# 새 얼개: 위=메뉴·제목·새 대화·점 세 개, 아래=입력칸(+·말하기)·네 개 탭
r("header{display:flex;align-items:center;height:56px;padding:0 4px;flex:none}","header{display:flex;align-items:center;height:64px;padding:0 12px;gap:8px;flex:none}header .ic{background:var(--card);border:1px solid var(--line)}header .pair{display:flex;background:var(--card);border:1px solid var(--line);border-radius:24px}header .pair .ic{background:none;border:0}#page header{padding:0 8px}#page header .ic{border:0;background:none}")
r("header b{display:block;font-size:18px;line-height:1.2}","header b{display:block;font-size:17px;line-height:1.25;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}")
r("<div><b>인공지능 AI</b><div id=\"st\">준비 중</div></div><button class=\"ic\" id=\"new\" aria-label=\"새 대화\"></button></header>","<div><b id=\"ttl\">인공지능 AI</b><div id=\"st\">준비 중</div></div><span class=\"pair\"><button class=\"ic\" id=\"new\" aria-label=\"새 대화\"></button><button class=\"ic\" id=\"more\" aria-label=\"더 보기\"></button></span></header>")
r("<button class=\"ic\" id=\"send\" aria-label=\"보내기\"></button></div></div></div>","<button class=\"ic\" id=\"mic\" aria-label=\"말로 하기\"></button><button class=\"ic\" id=\"send\" aria-label=\"보내기\"></button></div></div></div>")
r("#page{position:fixed;inset:0;","#go{display:grid;gap:2px;padding:10px 0;border-bottom:1px solid var(--line)}#go button{display:flex;align-items:center;gap:14px;min-height:50px;padding:0 12px;border-radius:12px;text-align:left}#go button:active{background:var(--tint)}#go svg{color:var(--green)}#go small{margin-left:auto;color:var(--soft);font-size:14px}.wave{display:flex;gap:4px;align-items:center;height:30px}.wave i{width:4px;height:100%;border-radius:2px;background:var(--green);animation:w .7s infinite alternate}.wave i:nth-child(2n){animation-delay:.25s}.wave i:nth-child(3n){animation-delay:.45s}@keyframes w{from{transform:scaleY(.2)}}#heard{min-height:60px;font-size:19px;line-height:1.5;margin:12px 0}#dlg .mi{display:flex;align-items:center;gap:14px;width:100%;text-align:left;padding:12px 4px;min-height:60px;border-radius:12px}#dlg .mi:active{background:var(--tint)}#dlg .mi svg{color:var(--green);flex:none}#dlg .mi small{display:block;color:var(--soft);font-size:14px}\n#page{position:fixed;inset:0;")
r("<button class=\"go\" id=\"new2\">새 대화</button><div id=\"chats\"></div><nav id=\"nav\"></nav>","<b style=\"font-size:22px;padding:4px 12px 10px\">인공지능 AI</b><button class=\"go\" id=\"new2\">새 대화</button><div id=\"go\"></div><input id=\"find\" type=\"search\" placeholder=\"지난 대화 찾기\" aria-label=\"지난 대화 찾기\"><div id=\"chats\"></div>")
r("#chats{flex:1;","#find{margin:10px 0 0;border:1px solid var(--line);background:var(--card);border-radius:12px;padding:10px 13px;width:100%}#drawer{z-index:6}#veil{z-index:5}#dlg{z-index:8}#chats{flex:1;")
r("set:'M4 8h10","chat:'M5 5h14a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1h-7l-5 4v-4H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z',mic:'M12 4a2.500 2.500 0 0 1 2.500 2.500v5a2.500 2.500 0 0 1-5 0v-5A2.500 2.500 0 0 1 12 4zM6 11.500a6 6 0 0 0 12 0M12 17.500V21',more:'M12 5.500v.1M12 12v.1M12 18.500v.1',set:'M4 8h10")
i=s.index("$('nav').replaceChildren");j=s.index("const field=")
s=s[:i]+"$('ttl').textContent=((S.chats.find(c=>c.id==C.id)||{}).title)||'새 대화';$('go').replaceChildren(...[['docs','자료와 공부','doc',S.docs.length],['mem','기억','mem',S.memories.length],['set','설정','set','']].map(x=>el('button',{on:()=>{drawer(0);open_(x[0])}},svg(x[2]),x[1],el('small',{},x[3]?x[3]+'개':''))))}\n"+s[j:]
r("S.chats.length?S.chats.map(","S.chats.length?S.chats.filter(c=>c.title.includes($('find').value.trim())).map(")
r("function open_(p){page=p;draw(1)}","function open_(p){page=p;draw(1);side()}")
# 모르는 것은 자료 화면 안으로
r("...S.docs.map(d=>el('div',{cls:'item'},el('div',{on:()=>call('notes'","el('button',{cls:'big',style:'margin:4px 0 14px',on:()=>open_('unk')},'모르는 것 '+S.unknowns.length+'개',el('br'),el('small',{style:'color:var(--soft)'},'자료에 없어서 답하지 못한 질문입니다.')),...S.docs.map(d=>el('div',{cls:'item'},el('div',{on:()=>call('notes'")
r("page=='notes'?open_('docs')","page=='notes'||page=='unk'?open_('docs')")
r("'복사'),last&&","'복사'),el('button',{on:()=>call('speak',{text:m.text})},'듣기'),last&&")
r("$('plus').onclick=()=>call('pickDoc',{chat:true});","$('plus').onclick=plus;$('more').onclick=more;$('mic').onclick=mic;$('find').oninput=side;")
r("$('plus').append(svg('plus'));","$('plus').append(svg('plus'));$('mic').append(svg('mic'));$('more').append(svg('more'));")
r("function grow(){","""const mi=(i,t,d,f,bad)=>el('button',{cls:'mi'+(bad?' danger':''),on:()=>{shut();f()}},svg(i),el('div',{},t,el('small',{},d)));
function plus(){dlg(el('h2',{},'넣기'),mi('doc','파일 넣고 물어보기','PDF, 문서, 코드. 이 대화에서 바로 묻습니다.',()=>call('pickDoc',{chat:true})),mi('ask','공부할 자료로 넣기','쌓아 두고 공부시킵니다.',()=>{open_('docs');call('pickDoc')}),mi('mem','기억시키기','내 생일, 습관, 일정처럼 짧은 것',()=>{$('q').value='기억해: ';$('q').focus();grow()}))}
function more(){const has=C.messages.length;dlg(el('h2',{},$('ttl').textContent),has&&mi('doc','대화 전체 복사','다른 앱에 붙여 넣을 수 있습니다.',()=>{call('copy',{text:C.messages.map(m=>(m.role=='user'?'나: ':'인공지능 AI: ')+m.text).join('\\n\\n')});toast('복사했습니다.')}),has&&mi('del','이 대화 지우기','지우면 되돌릴 수 없습니다.',()=>ask('이 대화를 지울까요?',$('ttl').textContent,'지우기',()=>call('deleteChat',{id:C.id}),1),1),mi('set','두뇌 바꾸기',S.model||'연결 안 됨',()=>open_('brain')))}
function mic(){dlg(el('h2',{},'듣고 있습니다'),el('div',{cls:'wave','aria-hidden':'true'},...Array.from({length:14},()=>el('i'))),el('div',{id:'heard'},''),el('div',{cls:'b'},el('button',{cls:'sub',on:()=>{call('listenStop');shut()}},'그만두기'),el('button',{cls:'go',on:()=>{const t=$('heard').textContent;call('listenStop');shut();if(t){$('q').value=t;grow();send()}}},'보내기')));call('listen')}
function grow(){""")
r("case'toast':","case'heard':if($('heard'))$('heard').textContent=e.text;break;case'toast':")
r("top:62px;","top:70px;")
i=s.index("h.append(el('button',{cls:'big',on:()=>{$('q').value='기억해: '");j=s.index('return h}',i)
s=s[:i]+"h.append(...['너는 누구야?','기억해: 나는 짧고 쉬운 답을 좋아해','오늘 할 일을 같이 정리해 줘'].map(t=>el('button',{cls:'big',on:()=>{$('q').value=t;grow();send()}},t)));"+s[j:]
r("'듣기')","speaking==m.text?'그만 듣기':'듣기')")
r("el('button',{on:()=>call('speak',{text:m.text})}","el('button',{on:()=>call('speak',{text:speaking==m.text?'':m.text})}")
r("let S={","let speaking='',S={")
r("case'heard':","case'speaking':speaking=e.text;chat();break;case'listenEnd':if($('heard'))shut();toast(e.text);break;case'heard':")
r("function shut(){","function shut(){if($('heard'))call('listenStop');")
r("()=>{call('listenStop');shut()}","shut");r("call('listenStop');shut();if(t)","shut();if(t)")
r("인공지능 AI 1.2 ·","인공지능 AI 1.3 ·")
open('next.html','w').write(s)
# 미리보기: 두뇌 대신 예시로 답하는 부분
mock='''<script>
{const on=e=>UI.on(JSON.parse(JSON.stringify(e)));let T=[],lt=[],n=3;const id=()=>'x'+(++n);
const A="하이브리드 본딩은 칩과 칩을 **구리끼리 바로 붙이는** 기술입니다. [1]\\n\\n- 납땜 돌기(범프)가 없어 더 촘촘하게 쌓습니다. [1]\\n- 두께가 얇아지고 열이 잘 빠집니다.\\n\\n| 방식 | 간격 |\\n|---|---|\\n| 범프 | 넓음 |\\n| 하이브리드 | 아주 좁음 |";
const src=[{doc:'d1',chunk:0,name:'적층 기술 정리.pdf'}];
const D={status:'ready',detail:'',gpu:true,owner:'',about:'',useDocs:true,backend:'auto',model:'예시 두뇌',lastBackup:0,setup:true,
memories:[{id:'m1',text:'답은 짧게, 쉬운 말로 해 주기'},{id:'m2',text:"'회의 요일'에 대한 맞는 답: 화요일",fix:true}],unknowns:['광자 검출기 효율은 어떻게 재나요?'],
docs:[{id:'d1',name:'적층 기술 정리.pdf',chars:18400,chunks:40,notes:0,studied:0}]};
const N_={d1:['하이브리드 본딩은 구리 패드를 직접 붙여 범프 없이 쌓는다.','열압착 본딩은 열과 압력으로 범프를 붙인다.','표면이 평탄해야 접합이 잘된다.']};
const chats={c1:[{role:'user',text:'하이브리드 본딩이 뭐야?',time:2},{role:'assistant',text:A,time:2,sources:src}],c2:[{role:'user',text:'내일 할 일 정리해 줘',time:1},{role:'assistant',text:'무엇을 하실지 말씀해 주시면 순서대로 정리하겠습니다.',time:1}]};let cur='c1';
const st=()=>on({type:'state',...D,chat:cur,chats:Object.keys(chats).filter(k=>chats[k].length).reverse().map(k=>({id:k,title:chats[k][0].text.slice(0,40)}))}),ch=()=>on({type:'chat',id:cur,messages:chats[cur]||[]}),all=()=>{st();ch()},say=t=>on({type:'toast',text:t});
const halt=()=>{T.forEach(clearTimeout);T=[]},later=(f,ms)=>T.push(setTimeout(f,ms));let part='';
function reply(){const q=chats[cur].at(-1).text,c=cur,know=/본딩|반도체|적층|파일|자료/.test(q),t=know?A:/^기억해/.test(q)?'네, 기억했습니다. ☰의 기억에서 확인하고 지울 수 있습니다.':'지금은 화면을 보여 드리는 미리보기라 정해진 말만 합니다. 실제 앱에서는 이 자리에 두뇌가 쓴 답이 나옵니다.';D.status='answering';all();const w=t.split(/(?<= )/);part='';w.forEach((x,i)=>later(()=>{part+=x;on({type:'piece',id:c,text:part})},500+i*70));later(()=>end(c,t,know),700+w.length*70)}
function end(c,t,k,stop){chats[c].push({role:'assistant',text:t,time:9,...(k?{sources:src}:{}),stopped:!!stop});D.status='ready';part='';all()}
const M={hello:all,ask(a){const d=D.docs.find(x=>x.id==a.doc);const m=a.text.match(/^기억해[: ]+(.+)/);if(m)D.memories.unshift({id:id(),text:m[1]});(chats[cur]=chats[cur]||[]).push({role:'user',text:a.text,time:9,...(d?{file:d.name}:{})});reply()},
stop(){halt();if(D.status=='answering'){if(part)end(cur,part,0,1);else{D.status='ready';all()}}else{D.status='ready';st();say('공부를 멈췄습니다.')}},again(){chats[cur].pop();reply()},
newChat(){halt();D.status='ready';cur=id();chats[cur]=[];all()},openChat(a){halt();D.status='ready';cur=a.id;all()},deleteChat(a){delete chats[a.id];if(cur==a.id){cur=id();chats[cur]=[]}all()},
remember(a){D.memories.unshift({id:id(),text:a.text.trim()});all();say('기억했습니다.')},forget(a){D.memories=D.memories.filter(m=>m.id!=a.id);st()},fix(a){D.memories.unshift({id:id(),text:"'"+a.question+"'에 대한 맞는 답: "+a.right,fix:true});st();say('고쳐서 기억했습니다.')},
clearUnknowns(){D.unknowns=[];st()},source(){on({type:'source',name:'적층 기술 정리.pdf',text:'하이브리드 본딩은 구리 패드를 직접 붙여 범프 없이 적층하는 기술이다. 패드 간격을 좁힐 수 있어 연결 수가 늘어난다.'})},
notes(a){const d=D.docs.find(x=>x.id==a.id);on({type:'notes',id:a.id,name:d.name,notes:(N_[a.id]||N_.d1).slice(0,d.notes).map(t=>({text:t,chunk:0}))})},deleteNote(a){const k=N_[a.id]||N_.d1;k.splice(k.indexOf(a.text),1);D.docs.find(x=>x.id==a.id).notes--;st();M.notes(a)},deleteDoc(a){D.docs=D.docs.filter(d=>d.id!=a.id);st()},
study(){const d=D.docs.find(x=>x.studied<x.chunks);D.status='studying';const go=()=>{d.studied=Math.min(d.chunks,d.studied+8);d.notes=Math.min(3,Math.ceil(d.studied/14));D.detail=d.name+' · '+Math.floor(d.studied*100/d.chunks)+'%';if(d.studied>=d.chunks){D.status='ready';st();say('공부를 마쳤습니다. 노트 3개를 남겼습니다.')}else{st();later(go,700)}};go()},
pickDoc(a){const d={id:id(),name:'예시 문서 '+(D.docs.length+1)+'.pdf',chars:9200,chunks:20,notes:0,studied:0};N_[d.id]=[...N_.d1];D.docs.unshift(d);st();say('미리보기라서 예시 문서를 넣었습니다.');if(a.chat)on({type:'attach',id:d.id,name:d.name})},
pickModel(){say('실제 앱에서는 파일 고르기 창이 열립니다.')},link(){say('실제 앱에서는 크롬이 열립니다.')},backup(){D.lastBackup=Date.now();st();say('실제 앱에서는 저장할 곳을 고릅니다.')},pickBackup(){say('실제 앱에서는 백업 파일을 고릅니다.')},diagnose(){say('실제 앱에서는 진단이 복사됩니다.')},open(){},copy(a){navigator.clipboard&&navigator.clipboard.writeText(a.text).catch(()=>{})},
set(a){D[a.key]=a.key=='useDocs'?a.value=='true':a.value;if(a.key=='backend')D.gpu=a.value!='cpu';all()},
speak(){say('실제 앱에서는 소리 내어 읽어 줍니다.')},listen(){lt.forEach(clearTimeout);'하이브리드 본딩이 뭐야?'.split(/(?<= )/).reduce((t,x,i)=>{t+=x;lt.push(setTimeout(()=>on({type:'heard',text:t}),700+i*600));return t},'')},listenStop(){lt.forEach(clearTimeout)}};
window.Native={call:(n,a)=>setTimeout(()=>(M[n]||(()=>{}))(JSON.parse(a)),0)}}
</script>
<script>'''
k=s.rindex('<script>');s=s[:k]+mock+s[k+8:]
r('<title>인공지능 AI</title>','<title>인공지능 AI 새 화면</title><meta name="cheomdan:search" content="휴대폰용 개인 AI 비서 앱 화면을 눌러 보는 미리보기. 대화, 자료 공부, 기억, 설정 탭과 파일 넣기, 말로 하기 버튼이 있고 정해진 예시로 답한다. 채팅 앱 시안, 클릭 시안.">')
import re
s=re.sub(r'<meta http-equiv="Content-Security-Policy"[^>]*>','',s)
dark=re.search(r'@media\(prefers-color-scheme:dark\)\{:root(\{[^}]*\})\}',s).group(1);light=re.search(r':root(\{[^}]*\})',s).group(1)
r('*{box-sizing',':root[data-theme=light]'+light+':root[data-theme=dark]'+dark+'\n*{box-sizing')
r('viewport-fit=cover','');r('maximum-scale=1,','maximum-scale=1')
r('인공지능 AI 1.3 ·','미리보기 ·')
# 넓은 화면에서는 휴대폰 폭으로
r('#app{height:100%;','.pv{font-size:13px;text-align:center;color:var(--soft);padding:5px 12px 0;flex:none}#app{height:100%;')
r('<div id="app">\n','<div id="app"><div class="pv">눌러 보는 미리보기 · 답과 자료는 예시입니다</div>\n')
r('<style>','<style>@media(min-width:600px){html{background:#8a958d!important}body{width:400px!important;max-height:860px;margin:auto!important;position:relative;transform:translateZ(0);border-radius:28px}}')
open('index.html','w').write(s)
