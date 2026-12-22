const {chromium}=require('playwright'),fs=require('fs'),assert=require('node:assert/strict'),path=require('path');
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH,args:['--no-sandbox']});
 try{
 const page=await browser.newPage({viewport:{width:412,height:915},isMobile:true,hasTouch:true});
 const errors=[];page.on('pageerror',e=>errors.push(e.message));
 const html=fs.readFileSync(path.join(__dirname,'../app/src/main/assets/ui.html'),'utf8');
 await page.route('**/*',r=>r.request().url()==='https://cheomdan-ai.invalid/'?r.fulfill({contentType:'text/html',body:html}):r.abort());
 await page.goto('https://cheomdan-ai.invalid/');
 await page.evaluate(()=>{
 const ch=new MessageChannel();window.__calls=[];
 ch.port1.onmessage=e=>{const q=JSON.parse(e.data);__calls.push(q);if(q.name==='hello')ch.port1.postMessage(JSON.stringify({type:'state',status:'none',owner:'',memories:[],chats:[],docs:[],unknowns:[],dailyOn:false,room:0,quiz:[],topics:[],report:null,part:-1}));};
 ch.port1.start();window.postMessage('cheomdan-native-v1',location.origin,[ch.port2]);
 });
 await page.getByRole('button',{name:'실행 도구 (두뇌 없이 사용)'}).click();
 await page.getByRole('button',{name:'제한 산술 실행',exact:true}).click();
 assert.equal(await page.locator('#q').inputValue(),'/실행 print 2+3*4');
 assert.equal(await page.evaluate(()=>__calls.filter(x=>x.name==='ask').length),0);
 await page.locator('#send').click();
 await page.waitForFunction(()=>__calls.some(x=>x.name==='ask'&&x.args.text==='/실행 print 2+3*4'));
 await page.locator('#q').fill('일반 대화');await page.locator('#send').click();
 assert.equal(await page.evaluate(()=>__calls.filter(x=>x.name==='ask').length),1);
 await page.locator('#menu').click();await page.locator('#go').getByText('실행 도구',{exact:true}).click();
 await page.getByRole('button',{name:'인터넷 검색',exact:true}).click();
 await page.locator('#q').fill('/검색 양자');await page.locator('#send').click();
 await page.waitForFunction(()=>__calls.some(x=>x.name==='ask'&&x.args.text==='/검색 양자'));
 for (const [label,command] of [['파일 분석','/파일분석 test.txt | 연구'],['스크립트 실행','/스크립트 repeat 3 { print 5 }'],['논문 검색','/논문검색 quantum computing'],['전문가 협업','/협업 기술 검토'],['음성 점검','/음성점검'],['자료 검색','/자료검색 test'],['자료 열람','/자료열람 id:test | 2'],['통합 검색','/통합검색 AI'],['스크립트 파일','/스크립트파일'],['JavaScript 실행','/자바스크립트 print(2)'],['JavaScript 파일','/자바스크립트파일']]) {
   const before = await page.evaluate(()=>__calls.filter(x=>x.name==='ask').length);
   await page.locator('#menu').click();await page.locator('#go').getByText('실행 도구',{exact:true}).click();
   await page.getByRole('button',{name:label,exact:true}).click();
   assert.equal(await page.evaluate(()=>__calls.filter(x=>x.name==='ask').length),before);
   await page.locator('#q').fill(command);await page.locator('#send').click();
   await page.waitForFunction(t=>__calls.some(x=>x.name==='ask'&&x.args.text===t),command);
 }
 assert.deepEqual(errors,[]);console.log('PASS: all eleven new tools require explicit send (mock native bridge)');console.log('PASS: no-model tool navigation, explicit command routing, no automatic execution, ordinary chat gated (mock native bridge)');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exit(1)})
