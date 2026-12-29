<template>
  <view class="page-container">
    <view class="tabs">
      <view v-for="(name,index) in tabs" :key="name" class="tab-item"
        :class="{ active: currentTab === index }" @tap="selectTab(index)">{{ name }}</view>
    </view>
    <view class="state" v-if="loading">正在加载优惠券…</view>
    <view class="state" v-else-if="failed" @tap="loadCoupons">加载失败，点击重试</view>
    <scroll-view scroll-y :show-scrollbar="false" class="coupon-list" v-else-if="filteredCoupons.length">
      <view class="coupon-card" v-for="coupon in filteredCoupons" :key="coupon.id" :class="{ 'is-disabled': currentTab === 2 }">
        <view class="coupon-left">
          <view class="amount-box">
            <text class="amount">{{ coupon.amount }}</text>
          </view>
          <text class="condition">{{ coupon.condition }}</text>
        </view>
        <view class="coupon-middle">
          <text class="title">{{ coupon.title }}</text>
          <text class="time">{{ coupon.time }}</text>
        </view>
        <view class="coupon-right">
          <button v-if="currentTab === 0" :disabled="receiving" class="action-btn" @tap="receiveCoupon(coupon)">领取</button>
          <button v-else-if="currentTab === 1" class="action-btn use-btn" @tap="useCoupon">去使用</button>
          <text v-else class="status-text">已失效</text>
        </view>
      </view>
    </scroll-view>

    <view v-else class="state">
      <view>暂无{{ tabs[currentTab] }}的优惠券</view>
      <button v-if="currentTab" class="action-btn" @tap="selectTab(0)">去领券</button>
      <button v-else class="action-btn" @tap="useCoupon">去逛逛</button>
    </view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import { useUserStore } from '@/stores/user';
import { promoApi } from '@/api/modules/promo';
import { couponLabel, couponCondition, couponValidity } from '@/utils/coupon';
import type { CouponVO, UserCouponVO } from '@/api/types/promo';

type CouponItem = {
  id: number;
  couponId?: number;
  amount: string;
  condition: string;
  title: string;
  time: string;
  claimed?: boolean;
};

const currentTab = ref(0);
const coupons = ref<CouponItem[]>([]);

const filteredCoupons = computed(() => {
  if (currentTab.value === 0) {
    return coupons.value.filter(c => !c.claimed);
  }
  return coupons.value;
});

const tabs = ['可领取', '已领取', '已失效'];
const user = useUserStore();
const loading = ref(true);
const failed = ref(false);
const receiving = ref(false);
let requestId = 0;

onLoad(options => { currentTab.value = options?.tab === 'owned' ? 1 : 0; });
onShow(() => {
  if (!user.isLogin) currentTab.value = 0;
  loadCoupons();
});

function selectTab(index: number) {
  if (index && !user.isLogin) return uni.navigateTo({url:'/pages/login/login'});
  if (currentTab.value === index) return;
  currentTab.value = index;
  loadCoupons();
}

async function loadCoupons() {
  const id = ++requestId;
  loading.value = true;
  failed.value = false;
  try {
    const list = currentTab.value === 0
      ? (await promoApi.couponList()).map(mapCoupon)
      : (await promoApi.myCoupons({status: currentTab.value === 1 ? 0 : 2})).map(mapUserCoupon);
    if (id === requestId) coupons.value = list;
  } catch {
    if (id === requestId) failed.value = true;
  } finally {
    if (id === requestId) loading.value = false;
  }
}

async function receiveCoupon(coupon: CouponItem) {
  if (!user.isLogin) return uni.navigateTo({url:'/pages/login/login'});
  if (receiving.value) return;
  receiving.value = true;
  try {
    await promoApi.claimCoupon(coupon.couponId || coupon.id);
    uni.showToast({ title: '领取成功', icon: 'success' });
    await loadCoupons();
  } catch (e) {
    console.warn('领取优惠券失败', e);
  } finally {
    receiving.value = false;
  }
}

function mapCoupon(coupon: CouponVO): CouponItem {
  return {
    id: coupon.id,
    couponId: coupon.id,
    amount: couponLabel(coupon),
    condition: couponCondition(coupon),
    title: coupon.name,
    time: couponValidity(coupon),
    claimed: (coupon.userReceivedCount || 0) >= (coupon.perUserLimit || 1),
  };
}

function mapUserCoupon(coupon: UserCouponVO): CouponItem {
  const c = coupon.coupon;
  return {
    id: coupon.id,
    couponId: coupon.couponId,
    amount: couponLabel(c),
    condition: couponCondition(c),
    title: c?.name || '',
    time: coupon.expireAt ? '有效期至' + coupon.expireAt.slice(0, 10) : '',
  };
}

function useCoupon() {
  uni.switchTab({ url: '/pages/index/index' });
}

</script>

<style scoped>
.page-container {height:calc(100vh - var(--window-top, 0px));display:flex;flex-direction:column;background:#f5f7f4;color:#17392f}
.tabs,.coupon-card,.coupon-middle,.coupon-left {display:flex;align-items:center}
.tabs {background:white;padding:0 28rpx;margin-bottom:12rpx}
.tab-item {position:relative;flex:1;text-align:center;line-height:100rpx;font-size:28rpx;color:#65746f}
.active {color:#00634b;font-weight:700}
.active:after {content:'';position:absolute;bottom:8rpx;left:40%;width:20%;height:6rpx;border-radius:6rpx;background:#00634b}
.coupon-list {flex:1;min-height:0;padding-bottom:env(safe-area-inset-bottom)}
.coupon-card {margin:22rpx 30rpx;background:white;border-radius:28rpx;overflow:hidden}
.coupon-left {position:relative;width:206rpx;background:linear-gradient(120deg,#fff2de,#ffe2d2);color:#b74015;min-height:194rpx;flex-direction:column;justify-content:center;align-self:stretch}
.coupon-left:before,.coupon-left:after {content:'';position:absolute;right:-12rpx;top:-12rpx;width:24rpx;height:24rpx;background:#f5f7f4;border-radius:50%}
.coupon-left:after {top:auto;bottom:-12rpx}
.amount {font:700 45rpx Arial}
.condition,.time {font-size:22rpx;margin-top:10rpx}
.time,.state,.status-text {color:#687a72}
.coupon-middle {flex:1;flex-direction:column;align-items:flex-start;min-width:0;padding:20rpx 18rpx 20rpx 26rpx;word-break:break-all}
.title {font-size:28rpx;font-weight:600}
.coupon-right {padding-right:22rpx;font-size:24rpx}
.action-btn {width:128rpx;line-height:68rpx;background:#c84315;color:white;font-weight:600;font-size:24rpx;border-radius:60rpx;padding:0}
.use-btn,.state .action-btn {background:#00634b}
.is-disabled {filter:grayscale(1)}
.state {padding:160rpx 0;text-align:center;font-size:28rpx}
.state .action-btn {margin-top:36rpx;width:180rpx}
</style>
