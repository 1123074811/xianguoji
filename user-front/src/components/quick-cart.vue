<template>
  <view class="quick-mask">
    <view class="backdrop" @tap="close" @touchmove.stop.prevent="noop"></view>
    <view class="quick-sheet" role="dialog" aria-label="选择商品规格">
      <view class="quick-close" role="button" aria-label="关闭" @tap="close">×</view>
      <view v-if="loading" class="notice">正在获取规格…</view>
      <view v-else-if="!product" class="notice" @tap="load">规格加载失败，点击重试</view>
      <template v-else>
        <view class="summary">
          <view v-if="art" class="photo fruit" :style="art"></view>
          <image v-else class="photo" mode="aspectFill" :src="resolveImageUrl(product.mainImage)" />
          <view class="summary-text">
            <view class="name">{{ product.name }}</view>
            <view class="unit" v-if="selected">¥{{ money(selected.price) }}</view>
            <view class="stock">{{ selected ? '库存 ' + selected.stock + ' 份' : '暂时售罄' }}{{ inBag ? ' · 袋中 ' + inBag + ' 件' : '' }}</view>
          </view>
        </view>
        <view class="label">选择规格<view class="see" @tap="seeDetails">商品详情 ›</view></view>
        <scroll-view scroll-y class="options" :show-scrollbar="false">
          <view class="options-grid">
            <view v-for="sku in product.skuList" :key="sku.id" class="choice" role="button"
              :class="{chosen:sku.id===selected?.id, sold:sku.stock<=0}" :aria-disabled="sku.stock<=0"
              @tap="choose(sku)"><text>{{ sku.specName }}</text><text>{{ sku.stock <= 0 ? '售罄' : '¥'+money(sku.price) }}</text></view>
          </view>
        </scroll-view>
        <view v-if="selected" class="quantity">
          <text>购买数量</text>
          <view class="stepper">
            <view role="button" aria-label="减少数量" :class="{muted:qty<=1}" @tap="adjust(-1)">−</view>
            <text>{{ qty }}</text>
            <view role="button" aria-label="增加数量" :class="{muted:qty>=limit}" @tap="adjust(1)">＋</view>
          </view>
        </view>
        <view v-if="selected" class="subtotal"><text>商品小计</text><text>¥{{ total }}</text></view>
        <view class="actions">
          <button class="confirm" :disabled="busy || !selected || inBag + qty > limit" @tap="add">
            {{ !selected ? '已售罄' : busy ? '正在加入…' : inBag + qty > limit ? '超出可加数量' : '加入购物袋' }}
          </button>
          <button v-if="selected" class="direct" :disabled="busy" @tap="buy">立即购买</button>
          <button v-else class="direct" @tap="seeDetails">查看到货提醒</button>
        </view>
      </template>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { initialSku, buyNow } from '@/utils/purchase';
import { catalogApi } from '@/api/modules/catalog';
import type { ProductDetailVO, SkuVO } from '@/api/types/catalog';
import { useCartStore } from '@/stores/cart';
import { useUserStore } from '@/stores/user';
import { orchardImage } from '@/utils/orchard';
import { resolveImageUrl } from '@/utils/image';

const props = defineProps<{ productId:number }>();
const emit = defineEmits(['close']);
const user = useUserStore();
const cart = useCartStore();
const product = ref<ProductDetailVO>();
const selected = ref<SkuVO>();
const busy = ref(false);
const loading = ref(false);
const qty = ref(1);
const inBag = computed(() => user.isLogin ?
  cart.items.find(row => row.skuId === selected.value?.id)?.quantity || 0 : 0);
const art = computed(() => orchardImage(product.value?.mainImage));
const limit = computed(() => Math.min(selected.value?.stock || 0, 9999));
const money = (price: string) => Number(price).toFixed(2);
const total = computed(() => (Math.round(Number(selected.value?.price) * 100) * qty.value / 100).toFixed(2));

function noop() {}
function seeDetails() {
  if (busy.value) return;
  const spec = selected.value ? '&skuId=' + selected.value.id + '&quantity=' + qty.value : '';
  uni.navigateTo({url: '/pagesA/goods-detail/index?id=' + props.productId + spec});
  close();
}
function buy() {
  if (busy.value || !selected.value) return;
  buyNow(selected.value.id, qty.value, user.isLogin);
  close();
}
function close() { if (!busy.value) emit('close'); }
function choose(sku: SkuVO) {
  if (busy.value || sku.stock <= 0 || sku.id === selected.value?.id) return;
  selected.value = sku;
  qty.value = 1;
}
function adjust(delta:number) {
  if (!busy.value && selected.value) qty.value = Math.max(1, Math.min(qty.value + delta, limit.value));
}
async function load() {
  if (loading.value) return;
  loading.value = true;
  try {
    const data = await catalogApi.productDetail(props.productId);
    selected.value = initialSku(data.skuList);
    product.value = data;
  } catch {
    product.value = undefined;
  } finally {
    loading.value = false;
  }
}
onMounted(() => {
  load();
  if (user.isLogin && !cart.items.length && cart.totalCount > 0) cart.refreshList().catch(() => {});
});

async function add() {
  if (busy.value || !selected.value || inBag.value + qty.value > limit.value) return;
  if (!user.isLogin) return uni.navigateTo({ url: '/pages/login/login?resume=cart' });
  busy.value = true;
  try {
    await cart.addToCart(selected.value.id, qty.value);
    emit('close');
    uni.showToast({ title: '已加入购物袋', icon: 'success' });
  } catch {
    // 请求层已展示错误，保留用户的选项以便调整。
  } finally {
    busy.value = false;
  }
}
</script>

<style lang="scss" scoped>
.quick-mask {position:fixed;inset:0;background:rgba(10,29,22,.44);z-index:3000;display:flex;align-items:flex-end;color:#163b30}
.backdrop {position:absolute;inset:0;touch-action:none}
.quick-sheet {overscroll-behavior:contain;max-height:92vh;overflow-y:auto;width:100%;box-sizing:border-box;position:relative;background:white;border-radius:42rpx 42rpx 0 0;padding:40rpx 34rpx calc(30rpx + env(safe-area-inset-bottom))}
.quick-close {position:absolute;right:20rpx;top:18rpx;width:80rpx;line-height:80rpx;text-align:center;color:#61766c;font-size:46rpx}
.summary,.quantity,.stepper {display:flex;align-items:center}
.photo {flex:none;width:178rpx;height:178rpx;border-radius:26rpx;background-color:#f6f7f3}
.fruit {display:flex;align-items:center;justify-content:center}
.fruit:before {content:'';width:85%;height:85%;background:url('/static/orchard/fruit.webp') no-repeat;background-size:300% 200%;background-position:inherit}
.summary-text {padding:0 60rpx 0 24rpx;min-width:0}
.name {font-size:32rpx;font-weight:600;line-height:1.35;display:-webkit-box;-webkit-line-clamp:2;-webkit-box-orient:vertical;overflow:hidden}
.stock {font-size:23rpx;color:#63776c}
.unit {font-size:42rpx;font-weight:bold;color:#00654b;line-height:1.5}
.notice {padding:80rpx 0;text-align:center}
.label,.quantity {font-size:29rpx;font-weight:600;margin:35rpx 0 18rpx}
.options {max-height:26vh}
.label,.subtotal,.actions {display:flex;justify-content:space-between;align-items:center}
.see {font-size:24rpx;font-weight:400;color:#456459}
.options-grid {display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:16rpx}
.choice {display:flex;align-items:center;justify-content:space-between;gap:8rpx;background:#f3f6f3;padding:17rpx 28rpx;border:2rpx solid transparent;border-radius:18rpx;font-size:27rpx;word-break:break-all}
.choice text:last-child {flex:none;font-weight:600}
.chosen {background:#e8f7ef;border-color:#007355;color:#006449;font-weight:600}
.sold,.muted {color:#9ca9a1}
.quantity {justify-content:space-between;border-top:1rpx solid #e8eee9;padding-top:20rpx;margin:30rpx 0}
.stepper {background:#f4f7f4;border-radius:45rpx;text-align:center}
.stepper view {width:78rpx;line-height:76rpx;font-size:36rpx}
.stepper text {min-width:52rpx}
.subtotal {margin-bottom:26rpx;font-weight:600;font-size:29rpx}
.subtotal text:last-child {font-size:36rpx;color:#00654b}
.actions {gap:18rpx}
.actions button {flex:1;margin:0;padding:0;border-radius:55rpx;font-size:29rpx;font-weight:600;background:#00654b;color:white;line-height:92rpx}
.actions .confirm {background:#e3f5eb;color:#00654b}
.actions button:after {border:none}
.actions button[disabled] {background:#edf1ee;color:#778780}
</style>
