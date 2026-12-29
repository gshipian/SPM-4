export const root=new URL('../',import.meta.url);
export const url=path=>new URL('api/v1/'+path,root);
export async function api(path,method='GET',data){
 const headers={'X-SPM':'1'};let body=data;
 if(data!==undefined && !(data instanceof FormData)){headers['Content-Type']='application/json';body=JSON.stringify(data)}
 const res=await fetch(url(path),{method,body,headers,credentials:'same-origin'});
 const v=await res.json();if(!res.ok||v.code!==0)throw Object.assign(new Error(v.message),{status:res.status});return v.data;
}
export function nav(){
 const bar=document.createElement('nav');
 for(const [key,label] of Object.entries({index:'首页',account:'账号',resource:'资源',assessment:'作业与测试',notice:'公告',post:'发帖与检索',community:'讨论与私聊'})){
 const a=document.createElement('a');a.href=new URL(key==='index'?'index.html':'pages/'+key+'/index.html',root);
 a.textContent=label;bar.append(a)}
 document.body.prepend(bar)
}
nav();
