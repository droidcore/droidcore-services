import fs from 'node:fs/promises';
const [port,url,photo]=process.argv.slice(2);const tabs=await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();const ws=new WebSocket(tabs.find(t=>t.type==='page').webSocketDebuggerUrl);await new Promise((resolve,reject)=>{ws.addEventListener('open',resolve,{once:true});ws.addEventListener('error',reject,{once:true});});let id=0;const pending=new Map();const errors=[];const wait=ms=>new Promise(r=>setTimeout(r,ms));
function cdp(method,params={}){return new Promise((resolve,reject)=>{const i=++id;pending.set(i,{resolve,reject});ws.send(JSON.stringify({id:i,method,params}));});}
ws.addEventListener('message',e=>{const m=JSON.parse(e.data);if(m.id){const p=pending.get(m.id);pending.delete(m.id);m.error?p?.reject(Error(m.error.message)):p?.resolve(m.result);}else if(m.method==='Runtime.exceptionThrown') errors.push(m.params.exceptionDetails.text+': '+JSON.stringify(m.params.exceptionDetails.exception?.description));else if(m.method==='Log.entryAdded' && m.params.entry.level==='error')errors.push(m.params.entry.text);else if(m.method==='Network.requestWillBeSent')console.log('HTTP',m.params.request.method,new URL(m.params.request.url).pathname);else if(m.method==='Page.javascriptDialogOpening')cdp('Page.handleJavaScriptDialog',{accept:true}).catch(()=>{});});
async function ev(expression){const r=await cdp('Runtime.evaluate',{expression,returnByValue:true,awaitPromise:true});if(r.exceptionDetails)throw Error(r.exceptionDetails.text);return r.result.value;}
async function until(condition){for(let i=0;i<80;i++){if(await ev(condition))return;await wait(150);}throw Error('Timed out condition: '+condition+' notice='+await ev('document.querySelector("#notice")?.textContent')+' state='+JSON.stringify(await ev(`({busy,logged:!!sessionMarker,hidden:document.querySelector('#dashboard').hidden,chip:document.querySelector('#store-chip').textContent})`))+' errors='+errors.join(';'));}
async function shot(name){let r=await cdp('Page.captureScreenshot',{format:'png'});await fs.writeFile('/tmp/droidcore-dashboard-'+name+'.png',Buffer.from(r.data,'base64'));}

try{
await cdp('Page.enable');await cdp('Runtime.enable');await cdp('Log.enable');await cdp('Network.enable');
await cdp('Emulation.setDeviceMetricsOverride',{width:1280,height:900,deviceScaleFactor:1,mobile:false});
await cdp('Page.navigate',{url});
await until('document.readyState==="complete" && !document.querySelector("#signin").hidden');
await shot('signin-flat');
await ev(`document.querySelector('#login-user').value='web_preview';document.querySelector('#login-password').value='disposable-test-password';document.querySelector('#login-button').click()`);
await until('!document.querySelector("#dashboard").hidden && /Store active/.test(document.querySelector("#store-chip").textContent)');
await ev(`document.querySelector('#tab-store').click()`);
await until('!document.querySelector("#store-panel").hidden && document.querySelector("#profile-panel").hidden && document.querySelector("#username-panel").hidden');
if(!await ev('document.querySelector("#activate-panel").hidden && document.querySelectorAll(".keyrow").length===1'))throw Error('Existing mobile ticket incorrectly permits activation');
await ev(`document.querySelector('#keys-list button').click()`);
await until('!document.querySelector("#activate-panel").hidden && /Store available/.test(document.querySelector("#store-chip").textContent)');
await shot('store-flat');
await ev(`document.querySelector('#tab-profile').click()`);await shot('account-flat');
await ev(`document.querySelector('#display-name').value='Web dashboard test';document.querySelector('#display-form').requestSubmit()`);
await until('document.querySelector("#welcome").textContent==="Web dashboard test"');
await ev(`document.querySelector('#tab-username').click();document.querySelector('#new-username').value='web_renamed';document.querySelector('#rename-password').value='disposable-test-password';document.querySelector('#rename-form').requestSubmit()`);
await until('document.querySelector("#handle").textContent==="@web_renamed"');
await ev(`document.querySelector('#tab-profile').click()`);let doc=await cdp('DOM.getDocument');let input=await cdp('DOM.querySelector',{nodeId:doc.root.nodeId,selector:'#photo-file'});await cdp('DOM.setFileInputFiles',{nodeId:input.nodeId,files:[photo]});
await until('!document.querySelector("#profile-image").hidden && document.querySelector("#profile-image").naturalWidth>0');
await ev(`document.querySelector('#tab-store').click();document.querySelector('#accept-terms').click();document.querySelector('#activate-store').click()`);
await until('!document.querySelector("#new-key-panel").hidden && document.querySelectorAll(".keyrow").length===1');
await cdp('Page.reload',{ignoreCache:true});
await until('document.readyState==="complete" && !document.querySelector("#dashboard").hidden && !document.querySelector("#store-panel").hidden && /Store active/.test(document.querySelector("#store-chip").textContent)');
if(!await ev('document.querySelector("#new-key-panel").hidden && document.querySelector("#profile-panel").hidden && !document.cookie.includes("DroidCoreBrowser")'))throw Error('Refresh leaked ticket or changed tab');
const cs=await cdp('Network.getAllCookies');if(!cs.cookies.some(c=>c.name==='__Secure-DroidCoreBrowser'&&c.httpOnly&&c.secure&&c.sameSite==='Strict'&&c.expires>0))throw Error('Secure persistent session cookie missing');
await cdp('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true});await shot('mobile-flat');
if(await ev('document.documentElement.scrollWidth>window.innerWidth+1'))throw Error('Mobile horizontal overflow');
await ev(`document.querySelector('#keys-list button').click()`);await until('document.querySelectorAll(".keyrow").length===0 && document.querySelector("#new-key-panel").hidden');
await ev(`document.querySelector('#tab-corefind').click()`);
await until('document.querySelector("#devices-list").textContent.includes("fixture_product")');
await ev(`Array.from(document.querySelectorAll('.device-actions button')).find(b=>b.textContent==='Lock').click()`);
await until('document.querySelector("#device-dialog").open');
if(!await ev('document.querySelector("#lost-contact") && !document.querySelector("#lost-release-mode")'))throw Error('Old Lost Mode options are still present');
await ev(`document.querySelector('#device-action-cancel').click()`);

await ev(`document.querySelector('#activation-password').value='disposable-test-password';document.querySelector('#activation-form').requestSubmit()`);
await until('!document.querySelector("#activation-result").hidden && /^dc_activate_[A-Za-z0-9_-]{43}$/.test(document.querySelector("#activation-code").textContent)');
if(!await ev('document.querySelector("#activation-qr").width>=174 && document.querySelector("#activation-qr").getContext("2d").getImageData(0,0,document.querySelector("#activation-qr").width,document.querySelector("#activation-qr").height).data.some((v,i)=>i%4===0&&v===0)'))throw Error('QR canvas was not drawn');

if(await ev('document.documentElement.scrollWidth>window.innerWidth+1'))throw Error('Mobile activation ticket overflow');
await ev(`document.querySelector('#clear-activation').click()`);
await until('document.querySelector("#activation-result").hidden && document.querySelector("#activation-code").textContent===""');

await ev(`Array.from(document.querySelectorAll('.device-actions button')).find(b=>b.textContent==='Ring').click();document.querySelector('#device-action-password').value='disposable-test-password';document.querySelector('#device-action-form').requestSubmit()`);
await until('document.querySelector("#devices-list").textContent.includes("ring · queued")');
await ev(`Array.from(document.querySelectorAll('.device-actions button')).find(b=>b.textContent==='Unlock DCS').click();document.querySelector('#unlock-risk').click();document.querySelector('#device-action-password').value='disposable-test-password';document.querySelector('#device-action-form').requestSubmit()`);
await until('!document.querySelector("#unlock-result").hidden && /^dc_unlock_[A-Za-z0-9_-]{43}$/.test(document.querySelector("#unlock-code").textContent)');
if(!await ev('document.querySelector("#unlock-qr").width>=174 && document.querySelector("#unlock-qr").getContext("2d").getImageData(0,0,document.querySelector("#unlock-qr").width,document.querySelector("#unlock-qr").height).data.some((v,i)=>i%4===0&&v===0)'))throw Error('Unlock QR canvas not drawn');

await ev(`document.querySelector('#tab-security').click()`);
await until('document.querySelector("#unlock-result").hidden && document.querySelector("#unlock-code").textContent==="" && document.querySelector("#unlock-qr").width===1 && !document.querySelector("#security-panel").hidden');
await ev(`document.querySelector('#current-password').value='disposable-test-password';document.querySelector('#new-password').value='new-disposable-password';document.querySelector('#confirm-password').value='new-disposable-password';document.querySelector('#password-form').requestSubmit()`);
await until('document.querySelector("#notice").textContent.includes("Password changed")');
await ev(`document.querySelector('#logout').click()`);await until('!document.querySelector("#signin").hidden');await cdp('Page.reload');await until('document.readyState==="complete" && !document.querySelector("#signin").hidden');
if(errors.filter(e=>!e.includes('401')).length)throw Error('Browser errors: '+errors.join('; '));
console.log('PASS: real tabs, profile edits, upload, ticket revocation, secure cookie refresh, logout, mobile layout');
}finally{ws.close();}
