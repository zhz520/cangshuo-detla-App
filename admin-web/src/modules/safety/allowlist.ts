const release=new Set(['/ops/publishing/versions','/ops/publishing/domains','/ops/publishing/agreements','/ops/publishing/words'])
export function allowed(method:'GET'|'POST',path:string):readonly string[]|undefined{
  if(method!=='GET'&&method!=='POST')return
  if(release.has(path))return []
  if(path==='/ops/publishing/blacklist'&&method==='GET')return ['after']
  if(path==='/ops/publishing/signals')return method==='GET'?['clubId','date']:[]
  if(path==='/ops/publishing/context'&&method==='GET')return ['clubId','date','signalId']
  if(path==='/ops/publishing/scan'&&method==='POST')return []
  if(path==='/ops/publishing/media')return method==='GET'?['clubId','after','kind']:[]
  if(path==='/ops/publishing/preview'&&method==='GET')return ['clubId','kind','itemId','revision','purpose','chunk']
  if(path==='/ops/publishing/closures')return method==='GET'?['after']:[]
  if(method==='GET'&&path==='/ops/publishing/precheck')return ['requestId']
  if(method==='POST'&&path==='/ops/publishing/restrictions')return []
}
