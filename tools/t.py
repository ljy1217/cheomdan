import os
os.chdir(os.path.dirname(os.path.abspath(__file__)))
import subprocess,threading,json,queue,shutil,time,os
from playwright.sync_api import sync_playwright
T='.';shutil.rmtree('d',ignore_errors=True);env={k:v for k,v in os.environ.items() if k not in('JAVA_TOOL_OPTIONS','_JAVA_OPTIONS')}
p=subprocess.Popen(['java','-Dfile.encoding=UTF-8','-Dstdout.encoding=UTF-8','-Dstdin.encoding=UTF-8','-cp',f'{T}/outh:/usr/share/java/json-android.jar:{T}/kotlinc/lib/kotlin-stdlib.jar','kr.cheomdan.ai.HarnessKt','d','http://127.0.0.1:8899/m','k.xml','s.xml'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,text=True,encoding='utf-8',env=env)
Q=queue.Queue();threading.Thread(target=lambda:[Q.put(l) for l in p.stdout],daemon=True).start();calls=[];errs=[]
import http.server
class H(http.server.BaseHTTPRequestHandler):
    def log_message(s,*a):pass
    def do_GET(s):
        r=s.headers.get('Range');f=int(r[6:-1]) if r else 0;N=4000000
        s.send_response(206 if f else 200);s.send_header('Content-Length',str(N-f))
        if f:s.send_header('Content-Range',f'bytes {f}-{N-1}/{N}')
        s.end_headers()
        try:
            for i in range(f,N,80000):s.wfile.write(b'x'*min(80000,N-i));time.sleep(.06)
        except Exception:pass
threading.Thread(target=http.server.ThreadingHTTPServer(('127.0.0.1',8899),H).serve_forever,daemon=True).start()
with sync_playwright() as pw:
    b=pw.chromium.launch();c=b.new_context(viewport={'width':384,'height':780},device_scale_factor=2,color_scheme='light',has_touch=True);g=c.new_page()
    g.on('pageerror',lambda e:errs.append(str(e)));g.on('console',lambda m:errs.append(m.text) if m.type=='error' else None)
    def call(n,a): calls.append(n);p.stdin.write(json.dumps({'n':n,'a':json.loads(a)},ensure_ascii=False)+'\n');p.stdin.flush()
    g.expose_function('__c',call);g.add_init_script('window.Native={call:(n,a)=>window.__c(n,a)}')
    html=open('../app/src/main/assets/ui.html').read();g.route('**/*',lambda r:r.fulfill(body=html,content_type='text/html'));g.goto('https://cheomdan-ai.invalid/')
    def pump(s=.6):
        e=time.time()+s
        while time.time()<e:
            try:l=Q.get(timeout=.05);g.evaluate('e=>UI.on(e)',json.loads(l))
            except queue.Empty:g.wait_for_timeout(10)
    def shot(n):
        o=g.evaluate("document.documentElement.scrollHeight>innerHeight||document.documentElement.scrollWidth>innerWidth");assert not o,n+' 화면 넘침';g.screenshot(path=n+'.png')
    pump(1);shot('1');g.fill('#q','안녕');g.click('#send');g.wait_for_timeout(250);shot('2');assert '두뇌' in g.inner_text('#toast');g.fill('#q','');g.click('text=시작하기');pump(1.2);shot('12');g.click('text=잠시 멈추기');pump(.6);shot('13');g.click('text=이어서 받기');pump(3.5);pump(1);assert '무엇을' in g.inner_text('#m')
    g.click('#menu');g.wait_for_timeout(300);g.click('#go >> text=설정');g.fill('#k2','재영');g.click('text=저장');pump();shot('3');g.click('#pback')
    assert '재영님' in g.inner_text('#m');shot('4')
    def say(t,s=2.5):g.fill('#q',t);g.click('#send');pump(s)
    say('안녕 인공지능 AI',2);assert g.locator('.ja').count()==1;g.click('.me >> text=기억하기');pump()
    g.click('#plus');g.click('text=파일 넣고 물어보기');pump();say('하이브리드 본딩이 뭐야?',.7);assert g.get_attribute('#send','aria-label')=='멈추기';pump(3);shot('5')
    g.click('.ct >> nth=0');pump();assert '범프 없이' in g.inner_text('#dlg');assert g.evaluate('UI.back()');
    say('길게 말해 줘',.4);g.click('#send');pump(1);assert '멈췄' in g.inner_text('#m')
    g.click('text=고쳐 주기 >> nth=-1');g.fill('#dlg textarea','짧게 말하기');g.click('text=기억시키기');pump();shot('6')
    g.click('#menu');g.wait_for_timeout(300);shot('7');g.click('#go >> text=자료');g.click('text=공부 시작');pump(.5);shot('8');pump(4);g.click('.item >> nth=0');
    g.click('.item div >> nth=0') if 0 else None;pump();shot('9');assert g.evaluate('UI.back()')and g.evaluate('UI.back()')and not g.evaluate('UI.back()')
    g.emulate_media(color_scheme='dark');g.click('#menu');g.wait_for_timeout(300);g.click('#go >> text=기억');shot('10');g.click('#pback')
    g.emulate_media(color_scheme='light')
    g.click('#menu');g.wait_for_timeout(300);g.click('#go >> text=매일 공부');pump(.2);shot('20');g.click('text=지금 공부하기');pump(4);shot('21');assert '보고' in g.inner_text('#pb') and '거절 403' in g.inner_text('#pb'),g.inner_text('#pb')
    g.click('.item >> nth=0');pump(.4);assert '원문 열기' in g.inner_text('#dlg');shot('22');g.evaluate('UI.back()')
    g.click('text=시험 보기 >> nth=-1');pump(3);g.evaluate("document.getElementById('pb').scrollTop=99999");shot('23');assert '찾아보고' in g.inner_text('#pb')
    g.evaluate('UI.back()');g.click('#new');pump(.4);shot('24');assert '공부 보고' in g.inner_text('#m')
    g.click('#mic');pump(.2);assert calls[-1]=='listen';shot('25')
    T='우리 프로그램을 계속 개발해야 되는데 ';n=len(calls)
    for k in range(1,9):g.evaluate("t=>UI.on({type:'heard',text:t})",(T*k).strip());g.wait_for_timeout(60)
    g.wait_for_timeout(1500);assert 'ask' not in calls[n:];shot('26')
    g.click('#halt');g.wait_for_timeout(200);assert calls[-1]=='listenStop' and g.input_value('#q').startswith('우리 프로그램') and 'ask' not in calls[n:];shot('27')
    g.fill('#q','앞에 쓴 글');g.click('#mic');g.evaluate("UI.on({type:'heard',text:'버릴 말'})");assert g.input_value('#q')=='앞에 쓴 글 버릴 말';g.click('#no');assert g.input_value('#q')=='앞에 쓴 글'
    g.fill('#q','');g.click('#mic');g.evaluate("UI.on({type:'heard',text:'안녕 인공지능 AI야'})");g.click('#send');pump(3);assert 'ask' in calls[-4:] and calls[-1]=='speak',calls[-5:];assert '안녕 인공지능 AI야' in g.inner_text('#m') and g.input_value('#q')==''
    g.click('#mic');g.evaluate("UI.on({type:'heard',text:'남길 말'})");g.evaluate("UI.on({type:'listenEnd',text:''})");assert g.input_value('#q')=='남길 말' and not g.evaluate("document.body.classList.contains('rec')")
    g.click('#mic');assert g.evaluate('UI.back()');g.fill('#q','')
    g.set_viewport_size({'width':384,'height':430});pump(.3);shot('11');assert not g.evaluate('window.hacked')
    print('errors',errs[:5]);print('ok',len(set(calls)));b.close()
p.kill()
