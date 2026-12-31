<template>
  <view class="result-container">
    <scroll-view scroll-y class="main-scroll">
      <!-- Status Card -->
      <view class="status-card card" :class="status">
        <view v-if="status === 'success'" class="icon-box">
          <svg-icon name="check" :size="80" color="#2E7D32" />
        </view>
        <text class="status-title">{{ statusTitle }}</text>
        
        <view v-if="status === 'success'" class="price-box">
          <text class="currency">¥</text>
          <text class="price">{{ payAmount }}</text>
        </view>
        <text class="status-desc">
          {{ statusDesc }}
        </text>

        <view class="btn-group">
          <button class="btn primary" @tap="goToOrderDetail">查看订单</button>
          <button class="btn outline" v-if="groupId" @tap="showGroup">查看拼团</button>
          <button v-else class="btn outline" @tap="goToHome">继续购物</button>
        </view>
      </view>

      <!-- Recommendations -->
      <view class="recommend-section" v-if="recommendations.length">
        <view class="section-header">
          <text class="title">精选推荐</text>
          <text class="desc">为您推荐更多时令好果</text>
        </view>
        <view class="goods-grid">
          <goods-card @quick="quickId = $event"
            v-for="item in recommendations" 
            :key="item.id" 
            :goods="item"
          />
        </view>
      </view>
    </scroll-view>
    <quick-cart v-if="quickId" :product-id="quickId" @close="quickId = 0" />
  </view>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue';
import { onLoad } from '@dcloudio/uni-app';
import GoodsCard from '@/components/goods-card.vue';
import QuickCart from '@/components/quick-cart.vue';
const quickId = ref(0);
import SvgIcon from '@/components/svg-icon.vue';
import { catalogApi } from '@/api/modules/catalog';
import { orderApi } from '@/api/modules/order';
import type { ProductVO } from '@/api/types/catalog';

const status = ref('checking');
const payAmount = ref('0.00');
const groupId = ref<number>();
const orderNo = ref('');
const recommendations = ref<ProductVO[]>([]);
const statusTitle = ref('正在核实订单');
const statusDesc = ref('');

onLoad(async options => {
  orderNo.value = options?.orderNo || '';
  try {
    if (!orderNo.value) throw new Error('缺少订单号');
    const order = await orderApi.detail(orderNo.value);
    groupId.value = order.groupBuyInstanceId;
    if (order.payStatus === 2 || order.status === 8) statusTitle.value = '已退款';
    else if (order.status === 6) statusTitle.value = '订单已取消';
    else if (order.status === 7) statusTitle.value = '退款中';
    else if (order.payStatus === 1) {
      status.value = 'success';
      payAmount.value = Number(order.payAmount).toFixed(2);
      const mock = ['MOCK', 'SANDBOX'].includes(order.payMethod?.toUpperCase() || '');
      statusTitle.value = mock ? '模拟支付成功' : '已支付';
      statusDesc.value = mock ? '仅用于演示，未发生真实扣款' : '订单已确认付款';
      if (order.payMethod === 'ZERO') {
        statusTitle.value = '订单已确认';
        statusDesc.value = '无需付款';
      }
    } else if (order.payMethod === 'OFFLINE') {
      statusTitle.value = order.deliveryType === 2 ? '订单已提交，到店付款' : '订单已提交，货到付款';
      statusDesc.value = '请在取货时向商家支付 ¥' + Number(order.payAmount).toFixed(2);
    } else {
      statusTitle.value = '订单已提交，待付款';
      statusDesc.value = '尚未收到付款确认，请在订单中查看进度';
    }
  } catch {
    statusTitle.value = '暂时无法确认支付状态';
    statusDesc.value = '请在订单中核实后再操作';
  }
});

onMounted(async () => {
  // 加载推荐商品
  try {
    recommendations.value = await catalogApi.recommend();
  } catch (e) {
    console.warn('加载推荐商品失败', e);
  }
});

function showGroup() {
  uni.redirectTo({ url: '/pagesC/group-buy/detail?id=' + groupId.value });
}
function goToHome() {
  uni.switchTab({ url: '/pages/index/index' });
}

function goToOrderDetail() {
  uni.redirectTo({ url: '/pagesB/order-detail/index?orderNo=' + orderNo.value });
}
</script>

<style lang="scss" scoped>
.result-container {
  height: calc(100vh - var(--window-top, 0px));
  display: flex;
  flex-direction: column;
  background-color: $color-bg-page;
}

.main-scroll {
  flex: 1;
  overflow: hidden;
  padding: $space-4;
}

.status-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: $space-5;
  text-align: center;
  border: 2rpx solid transparent;

  &.success {
    box-shadow: 0 0 80rpx rgba($color-primary, 0.1);
    border-color: rgba($color-primary, 0.05);
    .icon-box { background-color: rgba($color-primary, 0.1); color: $color-primary; }
  }

  &.failure {
    box-shadow: 0 0 80rpx rgba($color-price, 0.1);
    border-color: rgba($color-price, 0.05);
    .icon-box { background-color: rgba($color-price, 0.1); color: $color-price; }
  }

  .icon-box {
    width: 128rpx;
    height: 128rpx;
    border-radius: 50%;
    display: flex;
    align-items: center;
    justify-content: center;
    margin-bottom: $space-3;
    .iconfont { font-size: 80rpx; }
  }

  .status-title {
    font-size: 48rpx;
    font-weight: $weight-semibold;
    color: $color-text-primary;
    margin-bottom: $space-2;
  }

  .price-box {
    display: flex;
    align-items: baseline;
    gap: 4rpx;
    margin-bottom: $space-2;
    .currency { font-size: $font-sm; color: $color-text-primary; font-weight: $weight-medium; }
    .price { font-size: 64rpx; color: $color-text-primary; font-weight: bold; }
  }

  .error-box {
    background-color: rgba($color-price, 0.05);
    padding: $space-2 $space-4;
    border-radius: $radius-md;
    margin-bottom: $space-3;
    .error-text { font-size: $font-sm; color: $color-price; }
  }

  .status-desc {
    font-size: $font-sm;
    color: $color-text-secondary;
    margin-bottom: $space-5;
    max-width: 400rpx;
  }

  .btn-group {
    width: 100%;
    display: flex;
    flex-direction: column;
    gap: $space-3;

    .btn {
      width: 100%;
      height: 96rpx;
      border-radius: $radius-pill;
      font-size: $font-base;
      font-weight: $weight-semibold;
      display: flex;
      align-items: center;
      justify-content: center;
      &::after { border: none; }

      &.primary {
        background-color: $color-primary;
        color: #ffffff;
      }

      &.outline {
        background-color: transparent;
        border: 2rpx solid $color-divider;
        color: $color-primary;
      }
    }
  }
}

.recommend-section {
  margin-top: $space-5;

  .section-header {
    display: flex;
    justify-content: space-between;
    align-items: flex-end;
    margin-bottom: $space-4;

    .title { font-size: $font-md; font-weight: bold; }
    .desc { font-size: $font-xs; color: $color-text-secondary; }
  }

  .goods-grid {
    display: grid;
    grid-template-columns: repeat(2, 1fr);
    gap: $space-3;
  }
}
</style>
