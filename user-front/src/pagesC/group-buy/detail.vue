<template>
  <view class="gb-detail">
    <view v-if="!instance" class="card">
      <text>{{ failed ? '拼团不存在或加载失败' : '正在加载拼团…' }}</text>
      <button v-if="failed" @tap="refresh()">重新加载</button>
    </view>
    <template v-else>
    <view class="header card">
      <image v-if="instance?.mainImage" :src="resolveImageUrl(instance.mainImage)" mode="aspectFill" class="cover" />
      <view class="info">
        <text class="name">{{ instance?.productName || '拼团详情' }}</text>
        <view class="price-row">
          <text class="price">¥{{ instance?.groupPrice || '--' }}</text>
          <text class="size-tag">{{ instance?.targetSize }}人团</text>
        </view>
      </view>
    </view>

    <view class="status-card card">
      <template v-if="instance?.status === 1">
        <text class="status status-doing">拼团进行中</text>
        <text class="progress">{{remaining?'还差 '+remaining+' 人，全部付款后成团':'名额已满，等待团员付款'}}</text>
        <text class="countdown" v-if="countdown">剩余 {{ countdown }} 自动结束</text>
      </template>
      <template v-else-if="instance?.status === 2">
        <text class="status status-success">已成团</text>
        <text class="desc">团员已付款，可在订单中跟踪进度</text>
      </template>
      <template v-else-if="instance?.status === 3">
        <text class="status status-fail">拼团失败</text>
        <text class="desc">未达成团人数，请在订单中查看取消或退款进度</text>
      </template>
    </view>

    <view class="participants card">
      <text class="section-title">参团成员（{{ instance?.currentSize || 0 }}/{{ instance?.targetSize || 0 }}）</text>
      <view class="member-list">
        <view v-for="p in instance?.participants || []" :key="p.userId" class="member">
          <image :src="p.avatar ? resolveImageUrl(p.avatar) : defaultAvatar" class="avatar" />
          <text class="name">{{ p.nickname || '匿名用户' }}</text>
          <text v-if="p.isLeader" class="leader-tag">团长</text>
        </view>
        <view v-for="i in emptySlots" :key="'e'+i" class="member empty">
          <view class="avatar empty-avatar">?</view>
          <text class="name">待加入</text>
        </view>
      </view>
    </view>

    <view class="share-card card" v-if="instance?.shareCode && instance.status===1 && emptySlots>0">
      <text class="section-title">邀请好友参团</text>
      <view class="share-row">
        <text class="code">分享码：{{ instance.shareCode }}</text>
        <button class="copy-btn" @tap="copyShareCode">复制</button>
      </view>
    </view>

    <view class="action-bar">
      <template v-if="instance?.status === 1">
        <!-- #ifdef MP-WEIXIN -->
        <button v-if="emptySlots>0" class="btn btn-share" open-type="share">邀请好友</button>
        <!-- #endif -->
        <!-- #ifdef H5 -->
        <button v-if="emptySlots>0" class="btn btn-share" @tap="copyShareLink">复制邀请链接</button>
        <!-- #endif -->
        <button v-if="!meIsParticipant && emptySlots>0" class="btn btn-primary" @tap="goJoin">立即参团</button>
        <button v-else class="btn btn-primary" @tap="goOrders">查看订单</button>
      </template>
      <template v-else-if="instance?.status === 2">
        <button class="btn btn-secondary" @tap="goOrders">查看订单</button>
      </template>
      <template v-else>
        <button class="btn btn-secondary" @tap="goBack">返回</button>
      </template>
    </view>
    </template>
  </view>
</template>

<script setup lang="ts">
import { ref, computed, onUnmounted } from 'vue';
import { onLoad, onShow, onHide, onShareAppMessage } from '@dcloudio/uni-app';
import { promoApi } from '@/api/modules/promo';
import { useUserStore } from '@/stores/user';
import { resolveImageUrl } from '@/utils/image';
import type { GroupBuyInstanceVO } from '@/api/types/promo';

const instance = ref<GroupBuyInstanceVO | null>(null);
const userStore = useUserStore();
const now = ref(Date.now());
const defaultAvatar = '/static/images/logo.png';
let timer: any = null;

const remaining = computed(() => {
  if (!instance.value) return 0;
  return Math.max(0, (instance.value.targetSize || 0) - (instance.value.currentSize || 0));
});

const emptySlots = computed(() => Math.max(0, remaining.value));

const meIsParticipant = computed(() => {
  const myId = userStore.userInfo?.id;
  if (!myId) return false;
  return (instance.value?.participants || []).some(p => String(p.userId) === String(myId));
});

const countdown = computed(() => {
  if (!instance.value?.expireAt) return '';
  const t = new Date(instance.value.expireAt.replace(' ', 'T')).getTime() - now.value;
  if (t <= 0) return '';
  const h = Math.floor(t / 3600_000);
  const m = Math.floor((t % 3600_000) / 60_000);
  const s = Math.floor((t % 60_000) / 1000);
  if (h > 0) return `${h}时${m}分`;
  return `${m}分${s}秒`;
});

const failed = ref(false);
let instanceId = 0, shareCode = '', loading = false;
async function refresh() {
  if (loading) return;
  loading = true;
  failed.value = false;
  try {
    if (instanceId) instance.value = await promoApi.groupBuyDetail(instanceId);
    else if (shareCode) instance.value = await promoApi.groupBuyByShareCode(shareCode);
    failed.value = !instance.value;
  } catch {
    failed.value = true;
  } finally {
    loading = false;
  }
}

function copyShareCode() {
  if (!instance.value?.shareCode) return;
  uni.setClipboardData({ data: instance.value.shareCode });
}

function copyShareLink() {
  const code = instance.value?.shareCode || '';
  const path = `/pagesC/group-buy/share?code=${code}`;
  const base = typeof window !== 'undefined' ? window.location.origin : '';
  uni.setClipboardData({
    data: base ? base + '/#' + path : path,
    success: () => uni.showToast({ title: '链接已复制', icon: 'success' }),
  });
}

async function goJoin() {
  if (!instance.value) return;
  if(!userStore.isLogin){
    uni.navigateTo({url:'/pages/login/login?join='+instance.value.id});
    return;
  }
  if(instance.value.currentSize>=instance.value.targetSize) return uni.showToast({title:'名额已满，等待团员付款',icon:'none'});
  const url = `/pagesB/checkout/index?groupBuyInstanceId=${instance.value.id}`;
  uni.navigateTo({ url });
}

import {openGroupOrders as goOrders} from '@/utils/group-buy';

function goBack() {
  uni.navigateBack();
}

onLoad(options => {
  const opts = options || {};
  instanceId = Number(opts.id || opts.instanceId || 0);
  shareCode = opts.code || opts.shareCode || '';
});

onShow(() => {
  refresh();
  let ticks = 0;
  clearInterval(timer);
  timer = setInterval(() => {
    now.value = Date.now();
    if (++ticks % 12 === 0 && instance.value?.status === 1) refresh();
  }, 1000);
});
onHide(() => clearInterval(timer));

onShareAppMessage(() => {
  const name = instance.value?.productName || '鲜果记拼团';
  const price = instance.value?.groupPrice || '';
  const image = instance.value?.mainImage ? resolveImageUrl(instance.value.mainImage) : '';
  const code = instance.value?.shareCode || '';
  const leader = instance.value?.leaderName || '好友';
  return {
    title: `${leader}邀请你一起拼${name}，仅¥${price}`,
    path: `/pagesC/group-buy/share?code=${code}`,
    imageUrl: image,
  };
});

onUnmounted(() => {
  if (timer) clearInterval(timer);
});
</script>

<style lang="scss" scoped>
.gb-detail {
  min-height: calc(100vh - var(--window-top, 0px));
  box-sizing: border-box;
  padding: $space-3;
  padding-bottom: calc(#{$space-3} + env(safe-area-inset-bottom));
  background: $color-bg-page;
  display: flex;
  flex-direction: column;
  gap: $space-3;
}
.card {
  background: #fff;
  border-radius: $radius-md;
  padding: $space-4;
}
.header {
  display: flex;
  gap: $space-3;
  .cover {
    width: 180rpx;
    height: 180rpx;
    border-radius: $radius-sm;
    background: $color-bg-page;
  }
  .info { flex: 1; display: flex; flex-direction: column; justify-content: space-between; }
  .name { font-size: $font-base; font-weight: bold; }
  .price-row { display: flex; align-items: baseline; gap: $space-2; }
  .price { color: $color-primary; font-size: $font-lg; font-weight: bold; }
  .size-tag {
    font-size: 22rpx;
    color: $color-primary;
    background: $color-primary-bg;
    padding: 2rpx $space-2;
    border-radius: $radius-pill;
  }
}
.status-card {
  text-align: center;
  display: flex;
  flex-direction: column;
  gap: $space-1;
  .status { font-size: $font-md; font-weight: bold; }
  .status-doing { color: $color-primary; }
  .status-success { color: #16a34a; }
  .status-fail { color: #dc2626; }
  .progress { color: $color-text-secondary; }
  .countdown { color: $color-text-placeholder; font-size: $font-xs; }
  .desc { color: $color-text-secondary; font-size: $font-sm; }
}
.section-title {
  display: block;
  font-weight: bold;
  margin-bottom: $space-2;
}
.member-list {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: $space-3;
  .member {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 4rpx;
    .avatar { width: 96rpx; height: 96rpx; border-radius: 50%; background: $color-bg-page; }
    .empty-avatar {
      display: flex; align-items: center; justify-content: center;
      color: $color-text-placeholder;
      border: 2rpx dashed $color-divider;
    }
    .name {
      font-size: 22rpx;
      color: $color-text-secondary;
      max-width: 130rpx;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
    .leader-tag {
      font-size: 18rpx;
      color: #fff;
      background: $color-primary;
      padding: 0 $space-1;
      border-radius: $radius-pill;
    }
    &.empty .name { color: $color-text-placeholder; }
  }
}
.share-card {
  .share-row {
    display: flex;
    align-items: center;
    gap: $space-2;
    .code {
      flex: 1;
      font-family: monospace;
      letter-spacing: 2rpx;
      font-size: $font-md;
      color: $color-text-primary;
    }
    .copy-btn {
      background: $color-primary;
      color: #fff;
      font-size: $font-xs;
      padding: 0 $space-3;
      height: 56rpx;
      border-radius: $radius-pill;
      display: flex; align-items: center;
      &::after { border: none; }
    }
  }
}
.action-bar {
  margin-top: auto;
  padding-top: $space-2;
  display: flex;
  gap: $space-2;
  .btn {
    flex: 1;
    height: 88rpx;
    border-radius: $radius-pill;
    font-size: $font-base;
    display: flex; align-items: center; justify-content: center;
    &::after { border: none; }
  }
  .btn-primary { background: $color-primary; color: #fff; }
  .btn-share { background: $color-primary-bg; color: $color-primary; border: 2rpx solid rgba($color-primary, 0.3); }
  .btn-secondary { background: #00654b; color: #fff; }
  .btn-disabled { background: $color-divider; color: #fff; }
}
</style>
