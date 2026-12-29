<template>
  <view class="home-container">
    <view v-if="!homeReady" class="home-loading-mask">
      <view class="loading-logo">
        <image class="loading-logo-img" src="/static/images/logo.png" mode="aspectFit" />
      </view>
      <text class="loading-brand">鲜果记</text>
      <text class="loading-desc">正在准备新鲜好物...</text>
    </view>

    <scroll-view v-if="homeReady" scroll-y :show-scrollbar="false" class="main-scroll">
      <view class="hero" :class="{plain:!peach}">
        <view class="mast">
          <view class="wordmark"><image src="/static/images/logo.png" />鲜果记</view>
          <view class="place" @tap="choosePoint"><svg-icon name="line-pin" :size="32" color="#164739" /><text>{{ point?.name || '自提门店' }}</text><view class="caret"></view></view>
          <view class="round" aria-label="搜索" @tap="goToSearch"><svg-icon name="search" :size="40" color="#19372e" /></view>
          <view class="round" aria-label="消息" @tap="shortcut('message')"><svg-icon name="line-bell" :size="40" color="#19372e" /><text v-if="unread" class="dot">{{unread}}</text></view>
        </view>
        <view class="headline" @tap="heroTap">
          <view class="edition">{{peach?'鲜果特辑  /  PEACH':'鲜果记  /  FRESH'}}</view>
          <view class="big">{{peach?'一口桃气':'鲜果上新'}}<br/>{{peach?'满满夏天':'挑你喜欢'}}</view>
          <view class="try">{{peach?'¥'+Number(peach.minPrice).toFixed(2)+' 起　去尝鲜':'去选购'}}　→</view>
        </view>
      </view>
      <view class="links">
        <view v-for="item in actions" :key="item.id" @tap="shortcut(item.id)">
          <view class="medal" :style="{background:item.bg}"><svg-icon :name="item.icon" :color="item.color" :size="46" /></view>{{item.title}}
        </view>
      </view>
      <view class="benefits">
        <view class="section-header" @tap="openCoupons()">
          <view class="section-title"><svg-icon name="line-ticket" :size="40" color="#d6531c"/>领券中心</view>
          <view class="more-btn">全部优惠券 <svg-icon name="chevron-right" :size="28" color="#69796f"/></view>
        </view>
        <scroll-view v-if="sortedCoupons.length" scroll-x :show-scrollbar="false" class="ticket-scroll">
          <view class="tickets">
            <view v-for="coupon in sortedCoupons" :key="coupon.id" class="claim-ticket"
              :class="{claimed:isCouponClaimed(coupon)}" @tap="openCoupons(isCouponClaimed(coupon))">
              <view class="terms">
                <view class="amount">{{ couponLabel(coupon) }}</view>
                <view class="condition">{{ coupon.name || couponCondition(coupon) }}</view>
                <view class="validity" v-if="couponValidity(coupon)">{{ couponValidity(coupon) }}</view>
              </view>
              <view class="claim" @tap.stop="claimCoupon(coupon)">{{ isCouponClaimed(coupon) ? '已领取' : claiming === coupon.id ? '领取中' : '领取' }}</view>
            </view>
          </view>
        </scroll-view>
        <view v-else-if="!failed" class="empty" @tap="openCoupons(true)">暂无可领优惠券，查看券包 ›</view>
      </view>
      <view v-if="failed" class="retry" @tap="loadHomeData">加载失败，点击重试</view>
      <view v-else-if="!shopOpen && appStore.shopInfo" class="retry">店铺休息中，暂时无法下单</view>
      <!-- Group Buy Section Entry -->
      <view class="section-header" v-if="groupBuys.length">
        <text class="section-title">限时拼团</text>
        <view class="more-btn" @tap="goToGroupBuy">
          <text>更多</text>
          <svg-icon name="chevron-right" :size="24" color="#2E7D32" />
        </view>
      </view>
      <scroll-view v-if="groupBuys.length" scroll-x :show-scrollbar="false" class="group-buy-scroll">
        <view class="group-buy-list" :class="{solo:groupBuys.length===1}">
          <view
            v-for="item in groupBuys"
            :key="item.id"
            class="group-buy-card"
            @tap="goGroupDetail(item)"
          >
            <view v-if="orchardImage(item.mainImage)" class="group-buy-img fruit-photo" :style="orchardImage(item.mainImage)"></view>
            <image v-else class="group-buy-img" :src="resolveImageUrl(item.mainImage)" mode="aspectFill" />
            <view class="group-buy-info">
              <text class="group-buy-name">{{ item.productName }}</text>
              <view class="group-buy-meta">
                <text class="group-buy-tag">{{ item.groupSize }}人团</text>
                <text class="group-buy-count">{{ item.specName }}</text>
                <text v-if="groupBuys.length===1" class="group-buy-count">· {{ item.validHours }} 小时内成团</text>
              </view>
              <view class="group-buy-countdown" v-if="groupBuys.length>1 && item.endTime">
                <countdown-flip :end-time="item.endTime" compact />
              </view>
              <view class="group-buy-bottom">
                <view class="group-buy-price">
                  <text class="group-buy-symbol">¥</text>
                  <text>{{ formatAmount(item.groupPrice) }}</text>
                </view>
                <text class="group-buy-btn">{{ item.skuStock ? '去开团' : '已售罄' }}</text>
              </view>
            </view>
          </view>
        </view>
      </scroll-view>
      <view class="section-header"><text class="section-title">今日鲜选</text><view class="more-btn" @tap="browse">查看全部 <svg-icon name="chevron-right" :size="28" color="#69796f"/></view></view>
      <view class="goods-grid">
        <goods-card @quick="quickId = $event" v-for="item in featured" :key="item.id" :goods="item"/>
      </view>
      <view class="retry" v-if="!failed && !featured.length" @tap="browse">暂无推荐，去分类看看 ›</view>
    </scroll-view>
    <custom-tab-bar v-if="homeReady" active-path="pages/index/index" />
    <quick-cart v-if="quickId" :product-id="quickId" @close="quickId = 0" />
  </view>
</template>
<script setup lang="ts">
import { ref, computed } from 'vue';
import { couponLabel, couponCondition, couponValidity } from '@/utils/coupon';
import { onShow } from '@dcloudio/uni-app';
import GoodsCard from '@/components/goods-card.vue';
import QuickCart from '@/components/quick-cart.vue';
const quickId = ref(0);
import SvgIcon from '@/components/svg-icon.vue';
import CountdownFlip from '@/components/countdown-flip.vue';
import CustomTabBar from '@/components/custom-tab-bar.vue';
import { catalogApi } from '@/api/modules/catalog';
import { resolveImageUrl } from '@/utils/image';
import { promoApi } from '@/api/modules/promo';
import type { ProductVO } from '@/api/types/catalog';
import type { CouponVO, GroupBuyActivityVO } from '@/api/types/promo';
import { useAppStore } from '@/stores/app';
import { readHomePrefetchData, type HomePrefetchData } from '@/utils/home-prefetch';

import { useUserStore } from '@/stores/user';
import { shopApi } from '@/api/modules/shop';
import { startGroup } from '@/utils/group-buy';
import { request } from '@/api/request';
import { openBuyer } from '@/api/modules/buyer';
import { orchardImage } from '@/utils/orchard';
import type { PickupPointVO } from '@/api/types/shop';
const appStore = useAppStore();
const user=useUserStore();
const point=ref<PickupPointVO>(),unread=ref(0),failed=ref(false),peach=ref<ProductVO>();
const featured=computed(()=>[...recommendedGoods.value].sort((a,b)=>Number(!!orchardImage(b.mainImage))-Number(!!orchardImage(a.mainImage))));
const actions=[
 {id:'group',title:'限时拼团',icon:'line-team',bg:'#ffdae2',color:'#bc3455'},
 {id:'member',title:'会员中心',icon:'line-crown',bg:'#ffedb9',color:'#ba7208'},
 {id:'points',title:'积分商城',icon:'line-gift',bg:'#ffdace',color:'#bd442d'},
 {id:'alerts',title:'降价到货',icon:'line-bell',bg:'#d5f1d8',color:'#13794b'},
 {id:'chat',title:'在线客服',icon:'line-headset',bg:'#d7ebff',color:'#2965a1'}
];
function shortcut(id:string){
 if(id==='group')return goToGroupBuy();
 if(!user.isLogin)return uni.navigateTo({url:'/pages/login/login'});
 if(id==='message'||id==='chat')return uni.navigateTo({url:'/pagesC/'+id+'/index'});
 openBuyer(id);
}
function browse(){uni.switchTab({url:'/pages/category/category'})}
function heroTap(){if(peach.value)uni.navigateTo({url:'/pagesA/goods-detail/index?id='+peach.value.id});else browse()}
function choosePoint(){uni.navigateTo({url:'/pagesC/pickup-point/index?select=home'})}
async function extras(){
 unread.value=0;
 if(user.isLogin)request<number>({url:'/api/u/message/unread-count',optionalAuth:true,silent:true}).then(n=>unread.value=n).catch(()=>{});
 shopApi.pickupPointList().then(rows=>{point.value=rows.find(x=>x.id===uni.getStorageSync('preferredPoint'))||rows[0]}).catch(()=>{});
 catalogApi.productPage({keyword:'水蜜桃',size:6}).then(data=>peach.value=data.list.find(p=>p.totalStock>0&&p.name.includes('水蜜桃')&&orchardImage(p.mainImage))).catch(()=>peach.value=undefined);
}
const shopOpen = computed(() => appStore.shopInfo?.isOpen === 1);

onShow(() => {
  extras();
  const prefetched = readHomePrefetchData();
  if (prefetched) {
    applyHomePrefetchData(prefetched);
    return;
  } else {
    appStore.loadShopInfo();
  }
  loadHomeData();
});

const coupons = ref<CouponVO[]>([]);
const groupBuys = ref<GroupBuyActivityVO[]>([]);
const recommendedGoods = ref<ProductVO[]>([]);
const homeReady = ref(false);

function applyHomePrefetchData(data: HomePrefetchData) {
  coupons.value = data.coupons;
  groupBuys.value = data.groupBuys;
  recommendedGoods.value = data.recommendedGoods;
  homeReady.value = true;
  if (data.shopInfo) {
    appStore.shopInfo = data.shopInfo;
    appStore.deliverySetting = data.deliverySetting;
    appStore.loaded = true;
  }
}

async function loadHomeData() {
  failed.value=false;
  try {
    const [couponList, groupBuyPage, recList] = await Promise.all([
      promoApi.couponList(),
      promoApi.groupBuyPage({ page: 1, size: 6 }).catch(() => ({list:[]})),
      catalogApi.recommend(),
    ]);
    coupons.value = couponList;
    groupBuys.value = groupBuyPage.list;
    recommendedGoods.value = recList;
    homeReady.value = true;
  } catch (e) {
    failed.value=true;
    console.warn('首页数据加载失败', e);
    homeReady.value = true;
  }
}

function formatAmount(value: string | number) {
  const num = Number(value);
  if (!isFinite(num)) return value;
  return Number.isInteger(num) ? String(num) : num.toFixed(2).replace(/\.?0+$/, '');
}

function isCouponClaimed(coupon: CouponVO) {
  return (coupon.userReceivedCount || 0) >= (coupon.perUserLimit || 1);
}

const sortedCoupons = computed(() =>
  [...coupons.value].sort((a, b) => Number(isCouponClaimed(a)) - Number(isCouponClaimed(b))),
);

function openCoupons(owned = false) {
  uni.navigateTo({ url: '/pagesC/coupons/index' + (owned ? '?tab=owned' : '') });
}

const claiming = ref<number>();
async function claimCoupon(coupon: CouponVO) {
  if (!user.isLogin) return uni.navigateTo({url:'/pages/login/login'});
  if (isCouponClaimed(coupon)) return openCoupons(true);
  if (claiming.value !== undefined) return;
  claiming.value = coupon.id;
  try {
    await promoApi.claimCoupon(coupon.id);
    uni.showToast({ title: `已领取 ${couponLabel(coupon)} 优惠券`, icon: 'success' });
    coupon.userReceivedCount = (coupon.userReceivedCount || 0) + 1;
  } catch (e) {
    console.warn('领券失败', e);
  } finally {
    claiming.value = undefined;
  }
}

function goToSearch() {
  uni.navigateTo({ url: '/pagesA/search/index' });
}

function goToGroupBuy() {
  uni.navigateTo({ url: '/pagesC/group-buy/index' });
}

function goGroupDetail(item: GroupBuyActivityVO) {
  if (!item.skuStock) return goToGroupBuy();
  startGroup(item.id, user.isLogin);
}
</script>

<style lang="scss" scoped>
.home-container {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background-color: $color-bg-page;
  box-sizing: border-box;
  padding-bottom: calc(128rpx + env(safe-area-inset-bottom));
}

.home-loading-mask {
  position: fixed;
  inset: 0;
  z-index: 9999;
  background-color: $color-bg-page;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: $space-2;
}

.loading-logo {
  width: 128rpx;
  height: 128rpx;
  border-radius: 50%;
  background: #ffffff;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 12rpx 32rpx rgba(46, 125, 50, 0.12);
}

.loading-logo-img {
  width: 88rpx;
  height: 88rpx;
}

.loading-brand {
  margin-top: $space-2;
  font-size: $font-lg;
  font-weight: 700;
  color: $color-primary;
}

.loading-desc {
  font-size: $font-xs;
  color: $color-text-secondary;
}

.main-scroll {flex:1;min-height:0;background:#f5f7f4;color:#15392f}
.hero {
  background:linear-gradient(90deg,#d2effe99,transparent 54%),#c3e6fb url('/static/orchard/sky.webp') center 52%/cover;
  height:calc(542rpx + var(--status-bar-height, 0px));
  padding:var(--status-bar-height,0px) 30rpx 0;
  color:#103c31;
}
.hero.plain {background:linear-gradient(130deg,#f0f6d9,#adcdb8);position:relative}
.plain .headline:after {content:'';position:absolute;right:0;top:24%;width:365rpx;height:365rpx;background:url('/static/orchard/fruit.webp') 0 100%/300% 200%}
.mast,.wordmark,.round,.place,.links,.medal,.section-header,.section-title,.more-btn,.claim-ticket,.tickets {display:flex;align-items:center}
.mast {height:120rpx;gap:12rpx}
.wordmark {font:900 44rpx 'SimSun',serif;gap:8rpx;flex:none}
.wordmark image {width:56rpx;height:56rpx}
.place {margin-left:auto;max-width:242rpx;gap:4rpx;font-size:23rpx;font-weight:600;min-height:80rpx}
.caret {width:11rpx;height:11rpx;border-right:3rpx solid;border-bottom:3rpx solid;transform:rotate(45deg);margin:-5rpx 6rpx 0;flex:none}
.place text,.condition,.validity {overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.round {background:#ffffffcf;width:76rpx;height:76rpx;border-radius:50%;justify-content:center;position:relative;flex:none}
.dot {position:absolute;right:-5rpx;top:-6rpx;background:#dc532b;color:white;border-radius:30rpx;padding:0 10rpx;font:22rpx/32rpx Arial}
.headline {margin:35rpx 0 0 6rpx;font-size:24rpx}
.edition {font:700 20rpx Arial;letter-spacing:4rpx}
.big {font:900 63rpx/1.15 'STZhongsong','SimSun',serif;letter-spacing:-2rpx;margin:16rpx 0 28rpx}
.try {display:inline-block;padding:16rpx 23rpx;border-radius:60rpx;background:#005c45;color:white;font-weight:600}
.links {position:relative;margin-top:-43rpx;justify-content:space-around;border-radius:44rpx 44rpx 0 0;padding:28rpx 12rpx;background:white;text-align:center;font-size:24rpx;font-weight:600}
.links > view {flex:1;min-width:0;white-space:nowrap}
.medal {justify-content:center;width:82rpx;height:82rpx;margin:0 auto 10rpx;border-radius:30rpx}
.benefits {background:white;padding:0 30rpx 30rpx;border-radius:0 0 36rpx 36rpx}
.section-header {justify-content:space-between;padding:18rpx 30rpx 10rpx}
.section-title {font-size:36rpx;gap:12rpx;font-weight:700}
.benefits .section-header {border-top:1px solid #eef1ee;padding:6rpx 0 4rpx}
.benefits .section-title {font-size:32rpx}
.more-btn {font-size:24rpx;color:#607068;min-height:84rpx;gap:5rpx}
.tickets {gap:18rpx}
.claim-ticket {position:relative;flex:none;width:calc((100% - 18rpx) / 2);min-height:145rpx;padding:12rpx 17rpx 12rpx 19rpx;gap:6rpx;background:linear-gradient(110deg,#fff3df,#ffe4d7);border-radius:20rpx;color:#ba4215}
.claim-ticket:only-child {width:100%}
.claim-ticket:after,.claim-ticket:before {content:'';position:absolute;width:20rpx;height:20rpx;right:112rpx;border-radius:50%;background:white}
.claim-ticket:before {top:-10rpx}
.claim-ticket:after {bottom:-10rpx}
.terms {flex:1;min-width:0}
.amount {font:700 42rpx/1.2 Arial}
.condition {font-size:22rpx;margin-top:3rpx;color:#903b19}
.validity {font-size:19rpx;color:#955438;line-height:1.6}
.claim {position:relative;min-width:86rpx;text-align:center;border-radius:40rpx;background:#cd4819;color:white;font-size:22rpx;font-weight:600;line-height:54rpx}
.claim:before {content:'';position:absolute;inset:-22rpx -14rpx}
.claimed .claim {background:#fff9;color:#963819}
.goods-grid {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:22rpx;padding:0 30rpx 25rpx}
.retry,.empty {padding:24rpx;text-align:center;color:#825721;font-size:26rpx}
.group-buy-scroll {
  white-space: nowrap;
  box-sizing:border-box;
  padding: 0 30rpx 24rpx;

  .group-buy-list {
    display: inline-flex;
    gap: $space-3;
  }

  .solo {
    width: 100%;
    .group-buy-card {width:100%;display:flex;align-items:center;border-radius:28rpx}
    .group-buy-img {width:198rpx;height:198rpx;flex:none}
    .group-buy-info {flex:1;min-width:0;gap:9rpx;padding:16rpx 24rpx}
    .group-buy-name {font-size:28rpx}
    .group-buy-price {font-size:36rpx;color:#b83f1d}
    .group-buy-btn {font-size:24rpx;line-height:54rpx;padding:0 27rpx;background:#00654b}
  }
  .group-buy-card {
    width: 360rpx;
    background-color: #ffffff;
    border-radius: $radius-md;
    overflow: hidden;
    box-shadow: $shadow-card;
    flex-shrink: 0;
  }

  .group-buy-img {
    width: 100%;
    height: 200rpx;
    display: block;
  }

  .fruit-photo {display:flex;align-items:center;justify-content:center}
  .fruit-photo:before {content:'';height:156rpx;width:156rpx;background:url('/static/orchard/fruit.webp') no-repeat;background-size:300% 200%;background-position:inherit}
  .group-buy-info {
    padding: $space-3;
    display: flex;
    flex-direction: column;
    gap: $space-2;
  }

  .group-buy-name {
    font-size: $font-sm;
    font-weight: $weight-semibold;
    color: $color-text-primary;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .group-buy-meta {
    display: flex;
    align-items: center;
    gap: $space-2;
  }

  .group-buy-tag {
    padding: 4rpx 10rpx;
    border-radius: $radius-pill;
    background-color: rgba($color-price, 0.1);
    color: $color-price;
    font-size: 20rpx;
  }

  .group-buy-count {
    overflow:hidden;text-overflow:ellipsis;
    font-size: 20rpx;
    color: $color-text-secondary;
  }

  .group-buy-countdown {
    display: flex;
    align-items: center;
  }

  .group-buy-bottom {
    display: flex;
    align-items: center;
    justify-content: space-between;
  }

  .group-buy-price {
    display: flex;
    align-items: baseline;
    color: $color-price;
    font-size: $font-md;
    font-weight: $weight-semibold;
  }

  .group-buy-symbol {
    font-size: $font-xs;
  }

  .group-buy-btn {
    padding: 8rpx 18rpx;
    border-radius: $radius-pill;
    background-color: $color-primary;
    color: #ffffff;
    font-size: 22rpx;
  }
}

</style>
