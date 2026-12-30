<template>
  <view class="goods-card" hover-class="btn-active" @tap="handleTap">
    <view class="image-wrapper">
      <view v-if="art" class="orchard-img" :style="art"></view>
      <image v-else :src="imageSrc" mode="aspectFill" class="goods-image" @error="handleImageError" />
      <view v-if="inBag" class="bag-note">袋中 {{ inBag }} 件</view>
      <view v-else-if="goods.isGroupBuy" class="tag group-buy-tag">拼团</view>
      <view v-if="stock <= 0" class="out-of-stock-mask">已售罄</view>
    </view>
    <view class="info-wrapper">
      <text class="goods-name">{{ goods.name }}</text>
      <view class="price-row">
        <view class="price-box">
          <text class="currency">¥</text>
          <text class="price">{{ price }}</text>
          <text v-if="Number(goods.maxPrice) > Number(price)" class="currency">起</text>
        </view>
        <view v-if="stock > 0" class="select-buy" role="button" :aria-label="'选购' + goods.name"
          @tap.stop="emit('quick', goods.id)">选购</view>
        <text v-else class="sold">已售罄</text>
      </view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue';
import { useCartStore } from '@/stores/cart';
import { useUserStore } from '@/stores/user';
import { resolveImageUrl } from '@/utils/image';

const props = defineProps<{
  goods: any
}>();

import { orchardImage } from '@/utils/orchard';
const emit = defineEmits<{ (event: 'quick', id: number): void }>();
const art=computed(()=>orchardImage(props.goods.mainImage));
const cart = useCartStore();
const user = useUserStore();
const inBag = computed(() => user.isLogin ? cart.items.reduce((n, row) =>
  row.productId === props.goods.id ? n + row.quantity : n, 0) : 0);
const failedUrl = ref('');
const fallbackImage = '/static/images/logo.png';
const photo = computed(() => resolveImageUrl(props.goods.mainImage || props.goods.image));
const imageSrc = computed(() => photo.value && photo.value !== failedUrl.value ? photo.value : fallbackImage);
const price = computed(() => props.goods.isGroupBuy ? props.goods.groupBuyPrice : (props.goods.minPrice ?? props.goods.price ?? '0.00'));
const stock = computed(() => props.goods.totalStock ?? props.goods.stock ?? 0);

function handleTap() {
  uni.navigateTo({
    url: `/pagesA/goods-detail/index?id=${props.goods.id}`
  });
}

function handleImageError() {
  failedUrl.value = photo.value;
}
</script>

<style lang="scss" scoped>
.goods-card {
  background-color: $color-bg-card;
  border-radius: 30rpx;
  min-width: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;

  .image-wrapper {
    position: relative;
    width: 100%;
    // 微信小程序不支持 aspect-ratio，用 padding-bottom 固定图片比例
    height: 0;
    padding-bottom: 72%;
    background-color: $color-bg-page;

    .goods-image {
      position: absolute;
      top: 0;
      left: 0;
      width: 100%;
      height: 100%;
    }

    .tag {
      position: absolute;
      top: $space-1;
      left: $space-1;
      padding: 4rpx $space-2;
      border-radius: $radius-sm;
      font-size: $font-xs;
      font-weight: $weight-medium;
      
      &.group-buy-tag {
        background-color: rgba($color-primary, 0.9);
        color: #ffffff;
      }
    }

    .out-of-stock-mask {
      position: absolute;
      inset: 0;
      background-color: rgba(0,0,0,0.4);
      color: #ffffff;
      display: flex;
      align-items: center;
      justify-content: center;
      font-size: $font-base;
      font-weight: $weight-medium;
    }
  }

  .info-wrapper {padding:17rpx 20rpx 15rpx}
  .goods-name {
    display:block;
    white-space:nowrap;
    text-overflow:ellipsis;
    overflow:hidden;
    font-size:28rpx;
    line-height:44rpx;
    color:#172f27;
    font-weight:600;
  }
  .price-row,.price-box,.select-buy {display:flex;align-items:center}
  .price-row {justify-content:space-between;margin-top:8rpx;min-height:66rpx}
  .price-box {flex-wrap:wrap;align-items:baseline;gap:3rpx;color:#00634b;font-weight:700;min-width:0;font-variant-numeric:tabular-nums}
  .currency {font-size:21rpx}
  .price {font-size:32rpx}
  .select-buy {position:relative;flex:none;justify-content:center;width:100rpx;height:58rpx;color:#fff;background:#00654b;border-radius:32rpx;font-size:24rpx;font-weight:600}
  .select-buy:after {content:'';position:absolute;inset:-12rpx}
  .bag-note {position:absolute;left:12rpx;top:12rpx;padding:5rpx 14rpx;font-size:21rpx;border-radius:22rpx;background:#fffffff0;color:#005942;font-weight:600}
}
.orchard-img {position:absolute;inset:0;display:flex;justify-content:center;align-items:center}
.orchard-img:before {
  content:'';
  width:67%;
  padding-bottom:67%;
  background-image:url('/static/orchard/fruit.webp');
  background-size:300% 200%;
  background-position:inherit;
  filter:drop-shadow(0 10rpx 8rpx #69260422);
}

.sold {font-size:22rpx;color:#75827b}
</style>
