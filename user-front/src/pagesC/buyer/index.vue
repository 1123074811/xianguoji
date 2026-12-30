<template>
 <view class="buyer">
  <view v-if="searchable" class="query">
    <input v-model="filter" :placeholder="tab==='tickets'?'工单号或反馈内容':tab==='points'?'订单号或兑换券名称':'订单号'" confirm-type="search" @confirm="search" />
    <text class="green" @tap="search">查询</text><text class="sub" @tap="filter='';search()">清空</text>
  </view>
  <view v-if="error" class="box" @tap="load">加载失败，点击重试</view>
  <view v-else-if="loading" class="box">加载中…</view>
  <template v-else-if="info && (tab==='member'||tab==='points')">
   <member-card :info="info" :gold="tab==='points'" />
   <view v-if="tab==='member'">
    <view class="box"><view class="line" @tap="go('points')">可用积分　{{info.points}}<text class="pill">去兑换 ›</text></view>
     <view class="line" @tap="nav('coupons')">我的优惠券 <text>›</text></view></view>
    <view class="heading">成长与权益</view>
    <view class="box">
     <view v-for="tier in info.levels" :key="tier.id" class="line">
      <view>{{tier.name}}<view class="sub">{{tier.threshold}} 成长值起 · {{tier.benefit}}</view></view>
      <text class="green" v-if="level(info.growth,info.levels)===tier.name">当前等级</text>
     </view>
     <view class="sub">已完成订单扣除配送费和退款后，每满 1 元累计 1 成长值及 1 积分。售后审核期间暂不计入，退款后重算。积分不足抵扣时从后续收入补回。</view>
    </view>
   </view>
   <template v-else>
    <view class="heading" @tap="nav('coupons')">积分兑好礼　<text class="sub">我的券包 ›</text></view>
    <view class="box">
     <view v-for="(g,i) in info.gifts" :key="g.id" class="line">
      <view>{{g.name}}<view class="sub">{{g.cost}} 积分 · 30 天内有效 {{g.stock==null?'':'· 剩余 '+g.stock}}</view></view>
      <text v-if="g.stock===0" class="sub">已兑完</text>
      <text v-else-if="info.growth<g.threshold" class="sub">{{g.threshold}} 成长值解锁</text>
      <text v-else-if="info.points<g.cost" class="sub">积分不足</text>
      <text v-else class="pill" @tap="redeem(i,g)">立即兑换</text>
     </view>
    </view>
   </template>
   <view class="heading">{{tab==='points'?'积分收支':'成长明细'}} · 第 {{page}} 页</view>
   <view class="box">
    <template v-if="tab==='points'"><view v-for="(x,j) in info.spent" :key="j" class="line">{{x.name}}<text>−{{x.cost}}</text></view></template>
    <view v-for="x in info.earned" :key="x.orderNo" class="line" @tap="order(x.orderNo)">订单 {{x.orderNo}}<text class="green">+{{x.earned}}</text></view>
    <view v-if="!info.earned.length && (tab!=='points'||!info.spent.length)" class="sub">{{ tab==='points' ? '暂无积分收支记录' : '完成订单后在这里查看成长记录' }}</view>
   </view>
  </template>
  <template v-else-if="tab==='alerts'">
   <view class="line" @tap="nav('settings')">订阅管理 <text class="green">通知设置 ›</text></view>
   <view class="sub">在商品详情选择规格后开启提醒。满足条件后发送一次站内信，暂停期间保留订阅。</view>
   <view class="box">
    <view v-for="x in list" :key="x.skuId" class="line">
     <view @tap="product(x)">{{x.name || '原商品已下架'}}<view class="sub">{{x.specName}} · {{x.kind==='stock'?'到货提醒':'低于 ¥'+x.price+' 提醒'}}</view></view>
     <text class="green" @tap="cancelAlert(x.skuId)">取消订阅</text>
    </view>
    <view v-if="!list.length" class="line" @tap="shop">暂无订阅 <text class="pill">去选购</text></view>
    <view class="line" @tap="nav('message')">查看我的消息 <text>›</text></view>
   </view>
  </template>
  <template v-else-if="tab==='devices'">
   <view class="box"><view v-for="(x,i) in list" :key="i" class="line"><view>{{x.label}}<view class="sub">{{x.loggedAt}}</view></view><text class="green">{{Number(x.isCurrent)?'当前设备':'登录中'}}</text></view></view>
   <button v-if="list.length>1" @tap="confirmAction('退出其他设备','其他登录将失效','signout-others')">退出其他设备</button>
  </template>
  <template v-else-if="tab==='bills'">
   <view class="heading">本页净额　¥{{net}}</view>
   <view class="sub">已付款金额减去已完成的退款。演示支付未实际扣款。开票由商家处理。</view>
   <view v-if="!list.length" class="box">暂无账单</view>
   <view v-for="x in list" :key="x.orderNo" class="box">
    <view @tap="order(x.orderNo)">订单 {{x.orderNo}}　›</view>
    <view class="line">支付 ¥{{x.paid}} <text>退款 ¥{{x.refunded}}</text></view>
    <view v-if="x.reply">商家回复　{{x.reply}}</view>
    <view v-if="x.status===8">已全额退款</view>
    <view v-else-if="x.invoiceState==='issued'">
      <!-- #ifdef H5 -->
      <a class="green" :href="x.document" target="_blank" rel="noopener noreferrer">下载电子发票 ›</a>
      <!-- #endif -->
      <!-- #ifndef H5 -->
      <text class="green" @tap="copyDocument(x.document)">复制电子发票链接</text>
      <!-- #endif -->
    </view>
    <text v-else-if="x.status===5 && (!x.appliedAt||['more','rejected'].includes(x.invoiceState))" class="green" @tap="invoice(x)">{{x.appliedAt?'补充资料并重提':'申请开票'}} ›</text>
    <view v-else-if="x.appliedAt" class="sub">{{x.invoiceState==='processing'?'开票处理中':x.reply?'已处理':'已提交开票申请'}}</view>
   </view>
  </template>
  <template v-else-if="tab==='tickets'">
   <view class="line" @tap="nav('feedback')">服务工单 <text class="pill">提交反馈</text></view>
   <view v-if="!list.length" class="box">尚无反馈记录</view>
   <view v-for="x in list" :key="x.id" class="box">
    <view class="line">工单 #{{x.id}}<text>{{x.status?'已处理':'待处理'}}</text></view>{{x.content}}
    <view class="green" v-if="x.reply">商家回复　{{x.reply}}</view>
    <view v-if="x.rating" class="sub">已评价 {{x.rating}} 星</view>
    <view v-else-if="x.status" @tap="rate(x.id)" class="green">评价服务 ›</view>
   </view>
  </template>
  <template v-else-if="tab==='account'">
   <view class="box"><view class="line" @tap="nav('profile-complete')">个人信息 ›</view>
    <view class="line" @tap="go('phone')">换绑手机号 ›</view><view class="line" @tap="go('devices')">登录设备管理 ›</view>
    <view class="line red" @tap="closeAccount">注销账号 ›</view></view>
  </template>
  <template v-else-if="tab==='phone'">
   <view class="box">
    <input v-model="phone" type="number" maxlength="11" placeholder="新手机号"/>
    <view class="line"><input v-model="code" type="number" maxlength="6" placeholder="验证码"/><text class="green" @tap="send">获取验证码</text></view>
    <view class="sub">目前仅演示环境开放模拟短信换绑。换绑成功会退出其他设备。</view>
   </view><button @tap="bind">确认换绑</button>
  </template>
  <template v-else-if="tab==='privacy'||tab==='terms'">
   <view class="box" v-if="tab==='privacy'">
    <view class="heading">信息使用说明</view>手机号用于登录。地址和联系方式用于配送，定位用于核对服务范围。订单及售后记录用于履约与对账。评价、客服对话和上传的凭证用于处理你的请求。
    <view class="heading">管理个人信息</view>可在设置中暂停商品提醒和足迹记录，清除浏览缓存或撤回授权。设备定位权限请在浏览器或系统设置中管理。注销后保留交易、售后和相关服务记录。
   </view>
   <view class="box" v-else><view class="heading">鲜果记用户服务</view>提交前请核对商品规格、地址、门店、预约时段和优惠金额。演示通道不会发生真实扣款。订单详情可查看履约状态、联系门店或申请售后。
   <view class="heading">会员与售后</view>积分依据已完成订单计算，退款会调整成长与可用积分。兑换的券有效期 30 天。已完成订单可按剩余商品数量分别申请退款、换货或补发。</view>
  </template>
  <view v-if="searchable && !loading && !error && (page>1||hasNext)" class="line">
   <text class="green" @tap="change(-1)">{{page>1?'上一页':''}}</text>第 {{page}} 页
   <text class="green" @tap="change(1)">{{hasNext?'下一页':''}}</text>
  </view>
 </view>
</template>
<script setup lang="ts">
import {computed,ref} from 'vue';
import {onLoad,onShow} from '@dcloudio/uni-app';
import {getBuyer,postBuyer,member,openBuyer as go,subscribe,level,type Membership,type Gift} from '@/api/modules/buyer';
import {authApi} from '@/api/modules/auth';
import {useUserStore} from '@/stores/user';
import MemberCard from '@/components/member-card.vue';
const titles:Record<string,string>={member:'会员中心',points:'积分商城',alerts:'降价与到货',devices:'登录设备',account:'账号与安全',phone:'换绑手机号',privacy:'隐私政策',terms:'用户服务协议',bills:'账单与发票',tickets:'服务工单'};
const tab=ref('member'), info=ref<Membership|null>(null),list=ref<any[]>([]),loading=ref(false),error=ref(false),busy=ref(false);
const phone=ref(''),code=ref(''),store=useUserStore();
const net=computed(()=> (list.value.reduce((s,x)=>s+Math.round(Number(x.paid)*100)-Math.round(Number(x.refunded)*100),0)/100).toFixed(2));
onLoad(o=>{if(o?.tab && Object.prototype.hasOwnProperty.call(titles,o.tab))tab.value=o.tab;uni.setNavigationBarTitle({title:titles[tab.value]})});
onShow(load);
function cancelAlert(id:number){return act(()=>subscribe(id,false))}
const searchable=computed(()=>['member','points','tickets','bills'].includes(tab.value));
const page=ref(1),filter=ref(''),applied=ref('');
const hasNext=computed(()=>tab.value==='tickets'?list.value.length===50:tab.value==='bills'?list.value.length===100:
 !!info.value && (info.value.earned.length===30 || (tab.value==='points'&&info.value.spent.length===30)));
function change(step:number){if(!loading.value&&(step<0?page.value>1:hasNext.value)){page.value+=step;load()}}
function search(){page.value=1;applied.value=filter.value.trim();load()}
function copyDocument(url:string){uni.setClipboardData({data:url})}
let version=0;
async function load(){
 const seq=++version;
 const query=searchable.value?'?page='+page.value+'&q='+encodeURIComponent(applied.value):'';
 loading.value=true;error.value=false;
 try{
  if(['member','points'].includes(tab.value)){
    const data=await member(query);if(seq===version)info.value=data;
  }else if(['bills','devices','tickets','alerts'].includes(tab.value)){
    const data=await getBuyer<any[]>(tab.value+query);if(seq===version)list.value=data;
  }
 }catch{if(seq===version)error.value=true}finally{if(seq===version)loading.value=false}
}
const nav=(name:string)=>uni.navigateTo({url:'/pagesC/'+name+'/index'+(name==='coupons'?'?tab=owned':'')});
const order=(no:string)=>uni.navigateTo({url:'/pagesB/order-detail/index?orderNo='+no});
const product=(x:any)=>x.productId && uni.navigateTo({url:'/pagesA/goods-detail/index?id='+x.productId+'&skuId='+x.skuId});
const shop=()=>uni.switchTab({url:'/pages/category/category'});
async function act(action:()=>Promise<unknown>,success='操作成功'){
 if(busy.value)return;busy.value=true;
 try{await action();uni.showToast({title:success,icon:'none'});await load()}catch{}finally{busy.value=false}
}
function redeem(index:number,g:Gift){
 const requestKey='reward-'+Date.now()+'-'+Math.random().toString(36).slice(2);
 uni.showModal({title:'确认兑换',content:'使用 '+g.cost+' 积分兑换'+g.name+'，有效期 30 天。',success:r=>{
  if(r.confirm)act(()=>postBuyer('redeem',{index,requestKey,giftId:g.id,revision:g.revision}),'已放入券包');
 }})
}
function invoice(x:any){
 uni.showModal({title:x.appliedAt?'补充资料并重提':'申请开票',editable:true,content:x.title||'',placeholderText:'抬头及开票资料（80 字以内）',success:r=>{
  if(r.confirm && r.content?.trim())act(()=>postBuyer('invoice/'+x.orderNo,{text:r.content}),'申请已提交');
 }});
}
function rate(id:number){uni.showActionSheet({itemList:['1 星','2 星','3 星','4 星','5 星'],success:r=>act(()=>postBuyer('tickets/'+id+'/'+(r.tapIndex+1)))})}
function confirmAction(title:string,content:string,path:string){uni.showModal({title,content,success:r=>{if(r.confirm)act(()=>postBuyer(path))}})}
function send(){if(!/^1[3-9][0-9]{9}$/.test(phone.value))return uni.showToast({title:'请填写正确手机号',icon:'none'});act(()=>authApi.sendSms({phone:phone.value}),'验证码已发送')}
function bind(){act(async()=>{await postBuyer('phone',{phone:phone.value,code:code.value});await store.fetchProfile();uni.navigateBack()},'换绑完成')}
function closeAccount(){
 uni.showModal({title:'注销后不可恢复',content:'将清除登录身份、地址、收藏、购物袋、足迹和订阅，保留交易、售后及服务记录。',confirmText:'继续注销',success:r=>{
 if(r.confirm)uni.showModal({title:'输入“确认注销”',editable:true,success:async res=>{
 if(res.confirm&&res.content==='确认注销'){try{await postBuyer('close',{text:res.content});store.logout();uni.reLaunch({url:'/pages/login/login'})}catch{}}
 }})
 }})
}
</script>
<style scoped>
.query{display:flex;align-items:center;gap:22rpx;background:white;padding:20rpx 25rpx;border-radius:28rpx;margin-bottom:20rpx}
.query input{flex:1;min-width:0;font-size:25rpx}
.buyer{padding:28rpx;background:#f4f7f2;min-height:100vh;color:#18362e;line-height:1.7;font-size:28rpx;overflow-wrap:anywhere}
.heading{font-size:36rpx;font-weight:700;margin:32rpx 0 14rpx}.box{background:white;border-radius:35rpx;padding:24rpx 28rpx;margin:22rpx 0}
.line{display:flex;align-items:center;justify-content:space-between;gap:18rpx;padding:22rpx 0;border-bottom:1px solid #eaf1ec}.line:last-child{border:none}
.green,.sub,.pill{font-size:24rpx}.green,.pill{color:#00654b;font-weight:600;flex-shrink:0}.sub{color:#61756a;line-height:1.7;margin:8rpx 0}
.pill,button{background:#00654b;color:#fff;border-radius:48rpx;padding:10rpx 23rpx}.red{color:#af3825}
</style>