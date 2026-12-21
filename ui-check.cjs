const {chromium}=require('playwright'), fs=require('node:fs'), assert=require('node:assert/strict'), path=require('node:path');
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHEOMDAN_TEST_CHROMIUM || undefined,args:['--no-sandbox']});
 try{
 const page=await browser.newPage({viewport:{width:412,height:915},isMobile:true,hasTouch:true}); const errors=[]; page.on('pageerror',e=>errors.push(e.message));
 const html=fs.readFileSync(path.join(__dirname,'app/src/main/assets/ui.html'),'utf8');
 await page.route('**/*',r=>r.request().url()==='https://cheomdan-ai.invalid/'?r.fulfill({contentType:'text/html',body:html}):r.abort());
 await page.goto('https://cheomdan-ai.invalid/');
 assert.equal(await page.locator('#ttl').innerText(),'첨단 AI'); assert.equal(await page.evaluate(()=>typeof window.Native),'undefined');
 await page.evaluate(()=>{const ch=new MessageChannel();window.__bad=[];ch.port1.onmessage=e=>__bad.push(e.data);window.postMessage('invalid',location.origin,[ch.port2])});
 await page.waitForTimeout(100);assert.equal(await page.evaluate(()=>__bad.length),0);
 await page.evaluate(()=>{
 const ch=new MessageChannel();window.__calls=[];window.__testPort=ch.port1;
 const send=e=>ch.port1.postMessage(JSON.stringify(e));
 ch.port1.onmessage=e=>{const q=JSON.parse(e.data);__calls.push(q);
 if(q.name==='hello'){send({type:'state',status:'ready',memories:[],chats:[],docs:[],unknowns:[],dailyOn:false,room:0,quiz:[],topics:[],owner:'시험'});send({type:'chat',id:'x',messages:[]})}
 if(q.name==='ask'){send({type:'chat',id:'x',messages:[{role:'user',text:q.args.text},{role:'assistant',text:'<img src=x onerror=alert(1)> 시험 응답'}]})}
 };ch.port1.start();window.postMessage('cheomdan-native-v1',location.origin,[ch.port2]);
 });
 await page.waitForFunction(()=>document.querySelector('#st').textContent.includes('대기 중'));
 assert.equal(await page.evaluate(()=>__calls.filter(x=>x.name==='hello').length),1);
 await page.locator('#q').fill('안녕하세요');await page.locator('#send').click();
 await page.getByText('시험 응답',{exact:false}).waitFor();assert.equal(await page.evaluate(()=>__calls.find(x=>x.name==='ask').args.text),'안녕하세요');
 assert.equal(await page.locator('#m img').count(),0);assert.equal(await page.locator('#q').inputValue(),'');
 await page.locator('#menu').click(); await page.getByText('전문 분야 (12)',{exact:true}).click();
 assert.equal(await page.locator('button.big').filter({hasText:/자료 \d+개/}).count(),12);
 assert.deepEqual(errors,[]); console.log('PASS title, no legacy bridge, invalid handshake ignored, hello, ask payload, response display, inert markup, 12 rooms, no JS errors (mock native port)');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exit(1)})
