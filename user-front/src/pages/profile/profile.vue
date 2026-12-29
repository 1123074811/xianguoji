<template>
  <view class="profile-container">
    <scroll-view scroll-y :show-scrollbar="false" class="main-scroll">
      <view class="content">
        <view class="intro">
          <view class="who" @tap="goEditProfile">
            <image class="avatar" :src="userStore.userInfo?.avatar || '/static/images/logo.png'" mode="aspectFill"/>
            <text class="name">{{ userStore.isLogin ? userStore.userInfo?.nickname || '鲜果会员' : '登录 / 注册' }}</text>
            <svg-icon name="chevron-right" :size="34" color="#57786b"/>
          </view>
          <view class="icon-btn" aria-label="消息" @tap="handleServiceClick('message')"><svg-icon name="line-bell" :size="42" color="#153c32"/></view>
          <view class="icon-btn" aria-label="设置" @tap="handleServiceClick('settings')"><svg-icon name="line-gear" :size="42" color="#153c32"/></view>
        </view>
        <view class="panel member">
          <view @tap="buyer('member')"><member-card :info="info" :signed-in="userStore.isLogin" compact /></view>
          <view class="numbers">
            <view @tap="buyer('member')"><text>{{ info?.growth ?? '—' }}</text>成长值</view>
            <view @tap="buyer('points')"><text>{{ info?.points ?? '—' }}</text>积分</view>
            <view class="wallet" @tap="handleAssetClick('coupon')"><text>{{ userStore.userInfo?.couponCount ?? '—' }}</text>我的优惠券</view>
          </view>
        </view>
        <view class="panel order-section">
          <view class="heading" @tap="goToOrders('all')">我的订单<view class="more">全部订单 <svg-icon name="chevron-right" :size="28" color="#67756f"/></view></view>
          <view class="items">
            <view v-for="nav in orderNavs" :key="nav.id" @tap="goToOrders(nav.id)">
              <svg-icon :name="nav.icon" :size="48" color="#06674f"/>{{ nav.label }}
            </view>
          </view>
        </view>
        <view class="panel service-section">
          <view class="heading">常用服务</view>
          <view class="items">
            <view v-for="item in services" :key="item.id" @tap="handleServiceClick(item.id)">
              <svg-icon :name="item.icon" :size="46" color="#205449"/>{{ item.label }}
            </view>
          </view>
          <view class="numbers history">
            <view v-for="x in assets" :key="x.id" @tap="handleAssetClick(x.id)">{{ x.label }}<text>{{ x.value ?? '—' }}</text></view>
          </view>
        </view>
        <view class="panel extras">
          <view @tap="buyer('alerts')">降价与到货提醒 <text>›</text></view>
          <view @tap="buyer('bills')">支付、退款与发票 <text>›</text></view>
          <view @tap="buyer('tickets')">服务工单与评价 <text>›</text></view>
          <view @tap="handleServiceClick('settings')">设置与隐私 <text>›</text></view>
        </view>
        <view v-if="userStore.isLogin" class="panel logout" @tap="handleLogout">退出登录</view>
      </view>
    </scroll-view>
    <custom-tab-bar active-path="pages/profile/profile" />
  </view>
</template>
<script setup lang="ts">
import { ref, computed } from 'vue';
import { onShow } from '@dcloudio/uni-app';
import { useUserStore } from '@/stores/user';
import { authApi } from '@/api/modules/auth';
import SvgIcon from '@/components/svg-icon.vue';
import CustomTabBar from '@/components/custom-tab-bar.vue';

import MemberCard from '@/components/member-card.vue';
import {openGroupOrders} from '@/utils/group-buy';
import {member, openBuyer, type Membership} from '@/api/modules/buyer';
const info=ref<Membership|null>(null);
function buyer(tab:string){requireLogin(()=>openBuyer(tab))}
onShow(async () => {
  info.value = null;
  if (userStore.isLogin) {
    await Promise.allSettled([userStore.fetchProfile(),member().then(v=>info.value=v)]);
  }
});

const userStore = useUserStore();

const assets = computed(() => {
  const p = userStore.isLogin ? userStore.userInfo : null;
  return [
    { id: 'groupbuy', label: '我的拼团', value: p?.groupBuyCount },
    { id: 'favorite', label: '收藏夹', value: p?.favoriteCount },
    { id: 'footprint', label: '足迹', value: p?.footprintCount },
  ];
});

const orderNavs = [
  { id: 'unpaid', label: '待付款', icon: 'line-card' },
  { id: 'toship', label: '待发货', icon: 'line-box' },
  { id: 'toreceive', label: '待收货', icon: 'line-truck' },
  { id: 'evaluation', label: '待评价', icon: 'line-review' },
  { id: 'aftersale', label: '售后', icon: 'line-refund' }
];

const services = [
  { id: 'address', label: '收货地址', icon: 'line-pin' },
  { id: 'pickup', label: '自提点', icon: 'line-store' },
  { id: 'chat', label: '在线客服', icon: 'line-headset' },
  { id: 'feedback', label: '意见反馈', icon: 'line-feedback' }
];

function requireLogin(callback: () => void) {
  if (userStore.isLogin) {
    callback();
  } else {
    uni.navigateTo({ url: '/pages/login/login' });
  }
}

function goEditProfile() {
  requireLogin(() => {
    uni.navigateTo({ url: '/pagesC/profile-complete/index' });
  });
}

function goToOrders(id: string) {
  requireLogin(() => {
    if (id === 'evaluation') {
      uni.navigateTo({ url: '/pagesC/evaluation/index' });
    } else {
      // 通过全局标记把 tab 传给订单页
      uni.setStorageSync('orderActiveTab',id);
      uni.$emit('order:setTab', id);
      uni.switchTab({ url: '/pages/order/order' });
    }
  });
}

function handleAssetClick(id: string) {
  requireLogin(() => {
    if (id === 'favorite') {
      uni.navigateTo({ url: '/pagesC/favorite/index' });
    } else if (id === 'footprint') {
      uni.navigateTo({ url: '/pagesC/footprint/index' });
    } else if (id === 'coupon') {
      uni.navigateTo({ url: '/pagesC/coupons/index?tab=owned' });
    } else if (id === 'groupbuy') {
      openGroupOrders();
    }
  });
}

function handleServiceClick(id: string) {
  if (id === 'chat') {
    requireLogin(() => {
      uni.navigateTo({ url: '/pagesC/chat/index' });
    });
    return;
  }
  requireLogin(() => {
    if(id==='message')uni.navigateTo({url:'/pagesC/message/index'});
    else if (id === 'address') {
      uni.navigateTo({ url: '/pagesC/address/index' });
    } else if (id === 'pickup') {
      uni.navigateTo({ url: '/pagesC/pickup-point/index' });
    } else if (id === 'settings') {
      uni.navigateTo({ url: '/pagesC/settings/index' });
    } else if (id === 'feedback') {
      uni.navigateTo({ url: '/pagesC/feedback/index' });
    }
  });
}

async function handleLogout() {
  uni.showModal({
    title: '提示',
    content: '确定要退出登录吗？',
    success: async (res) => {
      if (res.confirm) {
        try { await authApi.logout(); } catch (e) { /* ignore */ }
        info.value = null;
        userStore.logout();
        uni.showToast({ title: '已退出登录', icon: 'success' });
      }
    }
  });
}
</script>

<style lang="scss" scoped>
.profile-container {
  background: linear-gradient(165deg,#dbf1e5, #f5f7f4 42%);
  color:#173a31;
  padding-bottom:calc(128rpx + env(safe-area-inset-bottom));
  box-sizing:border-box;
  height:100vh;
}
.main-scroll {height:100%}
.content {padding:calc(36rpx + var(--status-bar-height, 0px)) 30rpx 35rpx; display:flex; flex-direction:column; gap:22rpx}
.intro,.who,.icon-btn,.heading,.more,.items,.numbers,.extras > view {display:flex; align-items:center}
.intro {gap:10rpx; padding-bottom:6rpx}
.who {flex:1;min-width:0;gap:10rpx}
.name {font-size:36rpx;font-weight:700;white-space:nowrap;text-overflow:ellipsis;overflow:hidden}
.avatar {width:94rpx;height:94rpx;flex:none;border-radius:50%;border:4rpx solid white;margin-right:8rpx}
.icon-btn {justify-content:center;width:82rpx;height:82rpx;border-radius:50%;background:#ffffffad}
.panel {background:white;border-radius:32rpx;overflow:hidden;box-shadow:0 4rpx 22rpx #153e2d06}
.numbers > view,.items > view {flex:1;display:flex;align-items:center;justify-content:center;flex-direction:column;font-size:24rpx;gap:12rpx}
.numbers {padding:24rpx 0}
.numbers > view {gap:5rpx;line-height:1.35}
.numbers > view + view {border-left:1px solid #edf1ee}
.numbers text {font:700 40rpx Arial;font-variant-numeric:tabular-nums}
.wallet {color:#b74516}
.heading,.extras > view {justify-content:space-between;margin:0 30rpx}
.heading {height:90rpx;font-size:32rpx;font-weight:700}
.more {color:#61736c;font-size:24rpx;font-weight:400}
.items {padding:0 12rpx 19rpx}
.items > view {min-height:112rpx}
.history {border-top:1px solid #eff2f0;margin:0 20rpx;padding:0}
.history > view {flex-direction:row;gap:12rpx;height:96rpx;border:none!important}
.history text {font-size:29rpx;color:#00654b}
.extras > view {height:98rpx;font-size:28rpx}
.extras > view + view {border-top:1px solid #eff2f0}
.extras text {font-size:40rpx;color:#8ca198}
.logout {text-align:center;line-height:96rpx;font-size:28rpx;color:#ac462a}
</style>
