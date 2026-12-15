const id='[1-9][0-9]{0,18}'
const root='/ops/lifecycle/'
const reads=new RegExp('^(?:dashboard|intakes/'+id+'(?:/evidence)?|clubs/'+id+'(?:/runoff)?)$')
const writes=new RegExp('^(?:maintenance|intakes/'+id+'/(?:decision|finalize)|clubs/'+id+'/(?:profile|status|payments|runoff|close|referrals/'+id+'))$')

export function allowed(method:'GET'|'POST',path:string): readonly string[] | undefined {
  if(!path.startsWith(root)||path.split('/').some(s=>/^\d{19}$/.test(s)&&s>'9223372036854775807'))return
  const part=path.slice(root.length)
  if(method==='GET'&&part==='closures')return ['page']
  if((method==='GET'&&reads.test(part))||(method==='POST'&&writes.test(part)))return []
}
