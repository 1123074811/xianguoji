import { request } from '@/api/request';
export interface Tier {id:number;name:string;threshold:number;benefit:string}
export interface Gift {id:number;revision:number;stock:number|null;cost:number; name:string; threshold:number; amount:number; minimum:number}
export interface Membership {
  levels:Tier[];growth:number; points:number; gifts:Gift[];
  earned:{orderNo:string; earned:number}[];
  spent:{name:string;cost:number}[];
}
export interface Subscription {skuId:number;productId:number;name:string;specName:string;kind:'price'|'stock';price:number}
export interface Prefs {alerts:boolean;history:boolean}
export const level=(n:number,tiers:Tier[])=>[...tiers].reverse().find(t=>n>=t.threshold)?.name||'鲜果会员';
export const nextLevel=(n:number,tiers:Tier[])=>tiers.find(t=>t.threshold>n)?.threshold||tiers[tiers.length-1].threshold;
export const getBuyer=<T>(path:string)=>request<T>({url:'/api/u/buyer/'+path});
export const postBuyer=(path:string,data:object={})=>request<void>({url:'/api/u/buyer/'+path,method:'POST',data});
export const member=(query='')=>getBuyer<Membership>('member'+query);
export const alerts=()=>getBuyer<Subscription[]>('alerts');
export const subscribe=(skuId:number,enable:boolean)=>postBuyer('alerts',{skuId,enable});
export const openBuyer=(tab:string)=>uni.navigateTo({url:'/pagesC/buyer/index?tab='+tab});
