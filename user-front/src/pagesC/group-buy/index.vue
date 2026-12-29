<template>
  <scroll-view scroll-y :show-scrollbar="false" class="zone" @scrolltolower="more">
    <view class="hero">
      <view class="hero-top">
        <view class="title">一起拼鲜果</view>
        <view class="mine" @tap="myGroups">我的拼团 ›</view>
      </view>
      <view class="steps">支付开团　→　邀请好友　→　满员成团</view>
    </view>
    <view class="join">
      <view class="join-label"><svg-icon name="line-team" :size="42" color="#00654b" />好友邀请你拼团？</view>
      <view class="row">
        <input class="code" v-model="shareCodeInput" placeholder="输入好友分享码" maxlength="11" confirm-type="go" @confirm="goShareDetail" />
        <button class="lookup" :disabled="checking" @tap="goShareDetail">查看拼团</button>
      </view>
      <view class="error" v-if="codeError">{{ codeError }}</view>
    </view>
    <view class="section">正在拼团</view>
    <view v-for="item in groupGoods" :key="item.id" class="group-card">
      <view class="top" @tap="seeProduct(item)">
        <view v-if="orchardImage(item.mainImage)" class="cover harvest" :style="orchardImage(item.mainImage)"></view>
        <image v-else class="cover" mode="aspectFill" :src="resolveImageUrl(item.mainImage)" />
        <view class="info">
          <view class="name">{{ item.productName }}</view>
          <view class="spec"><text>{{ item.groupSize }}人团</text>{{ item.specName }}</view>
          <view class="price">¥{{ item.groupPrice }}<text v-if="Number(item.singlePrice)>Number(item.groupPrice)">单买 ¥{{ item.singlePrice }}</text></view>
        </view>
      </view>
      <view class="row footer">
        <view class="time">{{ item.totalJoinCount }} 人次参团<view>截止 {{ formatEndTime(item.endTime) }}</view></view>
        <button class="launch" :disabled="!item.skuStock" @tap="launch(item)">{{ item.skuStock ? '去开团' : '已售罄' }}</button>
      </view>
    </view>
    <view v-if="loading" class="hint">正在加载拼团…</view>
    <view v-else-if="failed" class="hint" @tap="load(page + 1)">活动加载失败，点击重试</view>
    <view v-else-if="!groupGoods.length" class="empty">
      <view class="fruit"></view>
      <view class="empty-title">暂时没有进行中的活动</view>
      <view class="hint">有分享码可以在上方查团，也可以先逛逛鲜果。</view>
      <button class="browse" @tap="browse">去选购鲜果</button>
    </view>
    <view v-else-if="groupGoods.length < total" class="hint" @tap="more">加载更多</view>
  </scroll-view>
</template>

<script setup lang="ts">
import {ref} from 'vue';
import {onShow} from '@dcloudio/uni-app';
import {promoApi} from '@/api/modules/promo';
import {orchardImage} from '@/utils/orchard';
import {resolveImageUrl} from '@/utils/image';
import {openGroupOrders, startGroup} from '@/utils/group-buy';
import {useUserStore} from '@/stores/user';
import SvgIcon from '@/components/svg-icon.vue';
import type {GroupBuyActivityVO} from '@/api/types/promo';

const user = useUserStore();
const groupGoods = ref<GroupBuyActivityVO[]>([]);
const page = ref(0), total = ref(0);
const loading = ref(false), failed = ref(false);
const shareCodeInput = ref(''), codeError = ref(''), checking = ref(false);

onShow(() => load(1));
async function load(next: number) {
  if (loading.value) return;
  loading.value = true;
  failed.value = false;
  if (next === 1) {
    page.value = 0;
    groupGoods.value = [];
  }
  try {
    const data = await promoApi.groupBuyPage({page:next, size:20});
    groupGoods.value = groupGoods.value.concat(data.list);
    total.value = data.list.length ? data.total : groupGoods.value.length;
    page.value = next;
  } catch {
    failed.value = true;
  } finally {
    loading.value = false;
  }
}
function more() {
  if (!failed.value && groupGoods.value.length < total.value) load(page.value + 1);
}
function myGroups() {
  if (user.isLogin) openGroupOrders();
  else uni.navigateTo({url:'/pages/login/login?resume=groups'});
}
function browse() { uni.switchTab({url:'/pages/category/category'}); }
function seeProduct(item: GroupBuyActivityVO) {
  uni.navigateTo({url:'/pagesA/goods-detail/index?id='+item.productId+'&skuId='+item.skuId});
}
function launch(item: GroupBuyActivityVO) {
  if (item.skuStock) startGroup(item.id, user.isLogin);
}
function formatEndTime(time:string) {
  return time?.replace('T',' ').slice(0,16);
}
async function goShareDetail() {
  if (checking.value) return;
  const code = shareCodeInput.value.trim().toUpperCase();
  if (!/^[A-Z0-9]{8,11}$/.test(code)) {
    codeError.value = '请检查分享码，需为 8 至 11 位字母或数字';
    return;
  }
  checking.value = true;
  codeError.value = '';
  try {
    const instance = await promoApi.groupBuyByShareCode(code);
    if (!instance?.id) throw new Error();
    uni.navigateTo({url:'/pagesC/group-buy/share?code='+code});
  } catch {
    codeError.value = '暂时无法查到拼团，请核对分享码后重试';
  } finally {
    checking.value = false;
  }
}
</script>

<style lang="scss" scoped>
.zone {height:calc(100vh - var(--window-top, 0px));background:#f5f7f2;color:#153c31}
.hero {background:linear-gradient(115deg,#064b3e,#157359);padding:48rpx 34rpx 82rpx;color:white}
.hero-top,.row,.top,.join-label {display:flex;align-items:center;justify-content:space-between}
.title {font-size:46rpx;font-weight:700;letter-spacing:1rpx}
.mine {font-size:25rpx;background:#ffffff22;padding:14rpx 24rpx;border-radius:38rpx}
.steps {font-size:25rpx;color:#e0f4df;margin-top:26rpx}
.join,.group-card,.empty {padding:30rpx;border-radius:30rpx;background:white;margin:0 28rpx 24rpx}
.join {position:relative;margin-top:-40rpx}
.join-label {justify-content:flex-start;gap:12rpx;font-size:30rpx;font-weight:600;margin-bottom:20rpx}
.row {gap:14rpx}
.code {min-width:0;flex:1;font-size:27rpx;background:#f4f7f4;padding:0 22rpx;height:82rpx;border-radius:18rpx}
button {border:none;margin:0;padding:0 28rpx;font-size:26rpx;font-weight:600;line-height:82rpx;background:#00654b;color:white;border-radius:20rpx}
button:after {border:0}
.error {color:#ad3c28;font-size:24rpx;margin-top:14rpx}
.section {font-size:34rpx;font-weight:700;margin:36rpx 32rpx 22rpx}
.cover {width:174rpx;height:174rpx;border-radius:20rpx;background:#f6f6f3}
.harvest {display:flex;align-items:center;justify-content:center}
.harvest:before {content:'';width:85%;height:85%;background:url('/static/orchard/fruit.webp') no-repeat;background-size:300% 200%;background-position:inherit}
.info {flex:1;min-width:0;margin-left:26rpx}
.name,.empty-title {font-size:31rpx;font-weight:600}
.spec {font-size:25rpx;color:#60746a;margin:16rpx 0}
.spec text {padding:5rpx 12rpx;margin-right:12rpx;background:#fff0ee;color:#b33321;border-radius:10rpx}
.price {font-size:38rpx;font-weight:700;color:#bd3f24}
.price text {font-weight:400;font-size:23rpx;margin-left:16rpx;color:#62756a}
.footer {margin-top:22rpx;padding-top:22rpx;border-top:1rpx solid #ecf0ec}
.time {line-height:1.6;font-size:23rpx;color:#567065}
.launch,.browse {border-radius:44rpx;padding:0 42rpx}
.empty {text-align:center;padding:50rpx 20rpx}
.fruit {width:170rpx;height:170rpx;background:url('/static/orchard/fruit.webp') 50% 0/300% 200%;margin:0 auto 26rpx}
.hint {text-align:center;font-size:25rpx;color:#64776f;padding:18rpx 0 30rpx}
.browse {display:inline-block}
</style>
