<template>
  <view class="cashier">
    <view class="amount">
      <view class="brand"><image src="/static/images/logo.png" />鲜果记</view>
      <view class="total"><text>¥</text>{{ info ? Number(info.amount).toFixed(2) : '—' }}</view>
      <view v-if="info" class="clock">{{ remaining ? '剩余付款时间 ' + countdown : '已到付款截止时间' }}</view>
    </view>
    <view class="sheet" v-if="info">
      <view class="row"><text>{{ info.group ? '拼团订单' : '订单编号' }}</text><text class="no">{{ no }}</text></view>
      <view class="title">选择付款方式</view>
      <view v-for="id in methods" :key="id" class="option" :class="{ active: selected === id }" @tap="selected = id">
        <view class="badge" :class="{ demo: demo(id) }">{{ labels[id][0] }}</view>
        <view class="copy"><view>{{ labels[id][1] }}</view><view class="sub">{{ labels[id][2] }}</view></view>
        <view class="radio">{{ selected === id ? '✓' : '' }}</view>
      </view>
      <view class="sub" v-if="!methods.length">当前客户端没有可用的付款方式，请联系商家。</view>
      <view class="sub" v-else-if="info.state === 'PENDING'">本单已发起支付，请先查询结果，再用原方式继续。</view>
    </view>
    <view class="message" v-if="notice">{{ notice }}</view>
    <view class="actions">
      <button :disabled="busy || !selected || !remaining" @tap="confirm">{{ action }}</button>
      <view class="links"><text @tap="refresh(true)">查询付款结果</text><text @tap="leave">查看订单</text></view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref, onUnmounted } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import { orderApi, type Cashier } from '@/api/modules/order';

const no = ref('');
const info = ref<Cashier>();
const busy = ref(false);
const notice = ref('');
const selected = ref('');
const remaining = ref(0);
const countdown = computed(() => [Math.floor(remaining.value / 60), remaining.value % 60]
  .map(x => String(x).padStart(2, '0')).join(':'));
const demo = (id: string) => id === 'MOCK' || id === 'SANDBOX';
const labels = computed<Record<string, string[]>>(() => ({
  MOCK: ['演', '模拟支付', '演示专用，不会扣除真实资金'],
  SANDBOX: ['测', '支付宝沙箱', '使用沙箱账户完成测试'],
  OFFLINE: info.value?.deliveryType === 2 ? ['店', '到店付款', '自提时向门店付款'] : ['送', '货到付款', '收到商品时向配送员付款'],
  ZERO: ['免', '无需付款', '优惠已抵扣全部金额'],
  WECHAT: ['微', '微信支付', '在微信内确认付款'],
  ALIPAY: ['支', '支付宝', '前往支付宝确认付款']
}));
const methods = computed(() => (info.value?.methods || []).filter(id => {
  // #ifdef MP-WEIXIN
  if (id === 'ALIPAY' || id === 'SANDBOX') return false;
  // #endif
  // #ifndef MP-WEIXIN
  if (id === 'WECHAT') return false;
  // #endif
  return !!labels.value[id];
}));
const action = computed(() => selected.value === 'MOCK' ? '确认模拟支付'
  : selected.value === 'ZERO' ? '确认订单' : selected.value ? '确认' + labels.value[selected.value][1] : '确认付款');

let until = 0;
let timer: ReturnType<typeof setInterval>;
function tick() {
  remaining.value = Math.max(0, Math.ceil((until - Date.now()) / 1000));
}
onLoad(options => {
  no.value = options?.orderNo || '';
  timer = setInterval(tick, 1000);
});
onUnmounted(() => clearInterval(timer));
onShow(() => refresh(true));
function leave() {
  if (!busy.value) uni.redirectTo({ url: '/pagesB/order-detail/index?orderNo=' + encodeURIComponent(no.value) });
}
async function load(query: boolean) {
  const data = await orderApi.cashier(no.value, query);
  if (data.status !== 0 || data.payStatus !== 0) {
    remaining.value = 0;
    until = 0;
    uni.redirectTo({ url: '/pagesB/payment-result/index?orderNo=' + encodeURIComponent(no.value) });
    return;
  }
  info.value = data;
  until = Date.now() + data.remaining * 1000;
  tick();
  if (!methods.value.includes(selected.value)) selected.value = methods.value[0] || '';
  notice.value = data.remaining ? '' : '订单已超时，请查看订单状态。';
}
async function refresh(query: boolean) {
  if (busy.value || !no.value) return;
  busy.value = true;
  try {
    await load(query);
  } catch {
    notice.value = '暂时无法核实付款状态，请稍后再查询。';
  } finally {
    busy.value = false;
  }
}

async function confirm() {
  if (busy.value || !remaining.value || !selected.value) return;
  busy.value = true;
  notice.value = '';
  try {
    const payMethod = selected.value;
    const { launch } = await orderApi.pay(no.value, { payMethod });
    // #ifdef H5
    if (launch.url && ['SANDBOX','ALIPAY'].includes(payMethod)) {
      const target = new URL(launch.url);
      const host = payMethod === 'SANDBOX' ? 'openapi-sandbox.dl.alipaydev.com' : 'openapi.alipay.com';
      if (target.origin !== 'https://' + host) throw new Error();
      window.location.assign(target.href);
      return;
    }
    // #endif
    // #ifdef MP-WEIXIN
    if (payMethod === 'WECHAT' && launch.paySign) {
      await uni.requestPayment({ provider: 'wxpay', timeStamp: launch.timeStamp, nonceStr: launch.nonceStr,
        package: launch.package, signType: 'RSA', paySign: launch.paySign });
    }
    // #endif
    await load(true);
  } catch {
    try { await load(true); } catch { /* 未核实前保留查单入口 */ }
    notice.value = '尚未确认付款，请查询结果，避免重复支付。';
  } finally {
    busy.value = false;
  }
}
</script>

<style scoped>
.cashier { box-sizing: border-box; min-height: calc(100vh - var(--window-top, 0px)); padding: 0 32rpx 300rpx; color: #153a30; background: linear-gradient(175deg,#d9f1e6,#f5f7f4 54%); }
.amount { padding: 58rpx 0 52rpx; text-align: center; }
.brand,.row,.option,.links { display:flex; align-items:center; }
.brand { justify-content:center; gap:14rpx; font-size:32rpx; font-weight:600; }
.brand image { width:44rpx; height:44rpx; }
.total { margin: 22rpx 0 16rpx; font-size:86rpx; font-weight:700; letter-spacing:-2rpx; }
.total text { font-size:46rpx; margin-right:10rpx; }
.clock { color:#72521a; font-size:26rpx; font-variant-numeric:tabular-nums; }
.sheet { padding:32rpx; background:#fff; border-radius:36rpx; }
.row,.links { justify-content:space-between; font-size:26rpx; }
.row { padding-bottom:30rpx; border-bottom:1px solid #eef2ee; }
.no,.sub { font-size:24rpx; color:#60736a; }
.title { font-size:32rpx; font-weight:700; padding:30rpx 0 10rpx; }
.option { padding:28rpx 22rpx; margin-top:18rpx; border:1px solid #e7ede9; border-radius:24rpx; gap:18rpx; }
.active { border-color:#007457; background:#effaf4; }
.copy { flex:1; font-weight:600; font-size:29rpx; }
.sub { margin-top:8rpx; font-weight:400; }
.badge,.radio { display:flex; align-items:center; justify-content:center; color:white; }
.badge { background:#17795e; width:64rpx; height:64rpx; border-radius:20rpx; }
.demo { background:#f9e7c5; color:#764600; }
.radio { width:36rpx; height:36rpx; border:1px solid #cedad4; border-radius:50%; font-size:25rpx; }
.active .radio { background:#006449; border-color:#006449; }
.message { padding:24rpx; text-align:center; font-size:26rpx; color:#93511c; }
.actions { position:fixed; bottom:0; left:0; right:0; background:white; padding:28rpx 36rpx calc(14rpx + env(safe-area-inset-bottom)); }
.actions button { background:#006449; color:white; border-radius:60rpx; line-height:96rpx; font-size:32rpx; font-weight:600; }
.actions button[disabled] { opacity:.5; }
.links { justify-content:space-around; color:#316456; }
.links text { padding:24rpx 12rpx; }
</style>
