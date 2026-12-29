<template>
 <view class="settings">
  <view class="group">
   <view class="line" @tap="openBuyer('account')">账号与安全 <text>换绑 · 登录设备　›</text></view>
   <view class="line" @tap="nav('address')">收货地址管理 <text>›</text></view>
   <view class="line" @tap="pick">默认自提门店 <text>›</text></view>
  </view>
  <view class="heading">通知与隐私</view>
  <view class="group">
   <view v-if="!ready" class="line" @tap="refresh">{{failed?'加载失败，点击重试':'读取偏好中…'}}</view>
   <template v-else>
    <view class="line">降价与到货站内提醒 <switch color="#00654b" :disabled="busy" :checked="prefs.alerts" @change="toggle('alerts',$event)" /></view>
    <view class="line">记录浏览足迹 <switch color="#00654b" :disabled="busy" :checked="prefs.history" @change="toggle('history',$event)" /></view>
   </template>
   <view class="line" @tap="erase">清空浏览足迹 <text>›</text></view>
   <view class="line" @tap="clear">清除首页缓存 <text>{{bytes}} B　›</text></view>
   <view class="line" @tap="openBuyer('privacy')">隐私政策 <text>›</text></view>
   <view class="line" @tap="withdraw">撤回授权并退出 <text>›</text></view>
  </view>
  <view class="heading">帮助与服务</view>
  <view class="group">
   <view class="line" @tap="openBuyer('tickets')">意见反馈与工单 <text>›</text></view>
   <view class="line" @tap="nav('chat')">在线客服 <text>›</text></view>
   <view class="line" @tap="openBuyer('terms')">用户服务协议 <text>›</text></view>
   <view class="line" @tap="about">关于鲜果记 <text>›</text></view>
  </view>
  <button @tap="logout">退出登录</button>
 </view>
</template>
<script setup lang="ts">
import {ref} from 'vue';
import {onShow} from '@dcloudio/uni-app';
import {useUserStore} from '@/stores/user';
import {getBuyer,openBuyer,postBuyer,type Prefs} from '@/api/modules/buyer';
import {authApi} from '@/api/modules/auth';
import {userApi} from '@/api/modules/user';
const store=useUserStore(),prefs=ref<Prefs>({alerts:false,history:false}),ready=ref(false),failed=ref(false),busy=ref(false),bytes=ref(0);
const nav=(path:string)=>uni.navigateTo({url:'/pagesC/'+path+'/index'});
const pick=()=>uni.navigateTo({url:'/pagesC/pickup-point/index?select=home'});
const about=()=>uni.showModal({title:'鲜果记',content:'鲜果选购、到店自提与同城配送。订单问题可从订单详情联系门店。',showCancel:false});
const cacheKey='home_prefetch_data';
function measure(){
 const data=uni.getStorageSync(cacheKey);
 bytes.value=data?encodeURIComponent(JSON.stringify(data)).replace(/%[0-9A-F]{2}/g,'x').length:0;
}
async function refresh(){
 measure();failed.value=false;
 try{prefs.value=await getBuyer<Prefs>('settings');ready.value=true}
 catch{ready.value=false;failed.value=true}
}
onShow(refresh);
async function toggle(k:keyof Prefs,e:any){
 if(busy.value)return;
 busy.value=true;
 const old=prefs.value[k];prefs.value[k]=e.detail.value;
 try{await postBuyer('settings',prefs.value)}catch{prefs.value[k]=old}
 finally{busy.value=false}
}
function confirm(title:string,content:string,action:()=>Promise<void>){
 uni.showModal({title,content,success:async r=>{if(r.confirm){try{await action()}catch{uni.showToast({title:'操作失败，请重试',icon:'none'})}}}})
}
const clear=()=>confirm('清除首页缓存','下次打开首页会重新加载商品。',async()=>{uni.removeStorageSync(cacheKey);measure()});
const erase=()=>confirm('清空浏览足迹','删除账号中保存的浏览记录。',async()=>{await userApi.clearFootprint();uni.showToast({title:'已清空'})});
function leave(){uni.removeStorageSync(cacheKey);store.logout();uni.reLaunch({url:'/pages/login/login'})}
const logout=()=>confirm('退出登录','确认退出当前设备？',async()=>{await authApi.logout();leave()});
const withdraw=()=>confirm('撤回授权','停止记录足迹，清除足迹及商品订阅，退出所有设备。系统定位权限需在设备上关闭。',async()=>{await postBuyer('withdraw');leave()});
</script>
<style scoped>
.settings{background:#f5f7f3;min-height:100vh;padding:24rpx 30rpx 60rpx;color:#17382e;font-size:28rpx}
.group,button{border-radius:36rpx;background:white;padding:5rpx 32rpx}.line{display:flex;align-items:center;justify-content:space-between;min-height:97rpx;border-bottom:1px solid #eaf0ed}.line:last-child{border:none}.heading,.line text{font-size:24rpx;color:#67786e}.heading{padding:28rpx 12rpx 12rpx}.line switch{transform:scale(.83);transform-origin:right}button{margin-top:30rpx;color:#a33d23;font-size:29rpx}button:after{border:0}
</style>