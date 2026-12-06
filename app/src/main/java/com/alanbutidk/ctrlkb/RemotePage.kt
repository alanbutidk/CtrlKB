package com.alanbutidk.ctrlkb

const val REMOTE_PAGE = """<!doctype html>
<html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>CtrlKB remote</title>
<style>
body{font:16px system-ui,sans-serif;margin:0;padding:12px;background:#111;color:#eee}
input,button{font:inherit;border-radius:6px;border:1px solid #444;background:#2a2a2a;color:#eee;padding:10px;box-sizing:border-box}
#pin,#box{width:100%;margin:4px 0}
#box{font-size:18px;border-color:#1e88e5}
.row{display:flex;flex-wrap:wrap;gap:6px;margin:6px 0}
.row button{flex:1 1 52px}
button.on{background:#1e88e5}
#st{min-height:1.3em;color:#f90}
</style></head><body>
<input id="pin" inputmode="numeric" autocomplete="off" placeholder="PIN shown on the TV">
<input id="box" autocomplete="off" autocorrect="off" autocapitalize="none" spellcheck="false" placeholder="type here">
<div id="st"></div>
<div class="row" id="mods"></div>
<div class="row" id="keys"></div>
<div class="row" id="fk"></div>
<script>
var pinEl=document.getElementById('pin'),box=document.getElementById('box'),st=document.getElementById('st');
var mod={c:false,a:false,s:false},modBtn={};
var S=String.fromCharCode(8203),comp=false;
var SP={Escape:111,Tab:61,Enter:66,Backspace:67,Delete:112,ArrowUp:19,ArrowDown:20,ArrowLeft:21,ArrowRight:22,Home:122,End:123,PageUp:92,PageDown:93,Insert:124};
var SYM={'-':69,'=':70,'[':71,']':72,';':74,"'":75,'/':76,',':55,'.':56,'`':68,' ':62};
SYM[String.fromCharCode(92)]=73;
function codeFor(ch){var l=ch.toLowerCase();if(l>='a'&&l<='z')return 29+l.charCodeAt(0)-97;if(l>='0'&&l<='9')return 7+l.charCodeAt(0)-48;return SYM[l]||0;}
function send(o){
  fetch('/k?p='+encodeURIComponent(pinEl.value),{method:'POST',body:JSON.stringify(o)}).then(function(r){
    st.textContent=r.ok?'':r.status==403?'wrong PIN':r.status==409?'no text field focused on the TV':r.status==429?'too many wrong PINs, toggle Rmt on the TV':'error '+r.status;
  }).catch(function(){st.textContent='cannot reach the TV';});
}
function clr(){mod.c=mod.a=mod.s=false;for(var k in modBtn)modBtn[k].className='';}
function key(code,e){send({k:code,c:mod.c||!!(e&&e.ctrlKey),a:mod.a||!!(e&&e.altKey),s:mod.s||!!(e&&e.shiftKey)});clr();}
function btn(parent,label,fn){
  var b=document.createElement('button');
  b.textContent=label;
  b.onmousedown=function(e){e.preventDefault();};
  b.onclick=function(){fn(b);box.focus();};
  parent.appendChild(b);
  return b;
}
[['Ctrl','c'],['Alt','a'],['Shift','s']].forEach(function(m){
  modBtn[m[1]]=btn(document.getElementById('mods'),m[0],function(b){mod[m[1]]=!mod[m[1]];b.className=mod[m[1]]?'on':'';});
});
[['Esc',111],['Tab',61],['Enter',66],['Bksp',67],['Del',112],['Left',21],['Up',19],['Down',20],['Right',22],['Home',122],['End',123],['PgUp',92],['PgDn',93]].forEach(function(k){
  btn(document.getElementById('keys'),k[0],function(){key(k[1]);});
});
for(var i=1;i<=12;i++){(function(n){btn(document.getElementById('fk'),'F'+n,function(){key(130+n);});})(i);}
function flush(){
  var v=box.value;
  box.value=S;
  if(v===''){key(67);return;}
  var t=v.split(S).join('');
  if(!t)return;
  if((mod.c||mod.a)&&t.length==1&&codeFor(t)){key(codeFor(t));return;}
  send({t:t});
  clr();
}
box.addEventListener('compositionstart',function(){comp=true;});
box.addEventListener('compositionend',function(){comp=false;flush();});
box.addEventListener('input',function(){if(!comp)flush();});
box.addEventListener('keydown',function(e){
  var c=SP[e.key];
  if(!c&&/^F([1-9]|1[0-2])$/.test(e.key))c=130+parseInt(e.key.slice(1),10);
  if(c){e.preventDefault();key(c,e);return;}
  if((e.ctrlKey||e.altKey||mod.c||mod.a)&&e.key.length==1){
    var k=codeFor(e.key);
    if(k){e.preventDefault();key(k,e);}
  }
});
box.value=S;
box.focus();
</script></body></html>
"""
