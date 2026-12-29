<template>
  <view class="category-container">
    <!-- Top Search Bar -->
    <view class="header-sticky">
      <view class="brand-area">
        <image class="brand-logo" src="/static/images/logo.png" mode="aspectFit" />
        <text class="brand-name">鲜果记</text>
      </view>
      <view class="search-box" @tap="goToSearch">
        <svg-icon name="search" :size="34" color="#5f766d" />
        <text class="search-placeholder">搜索商品</text>
      </view>
      <svg-icon name="line-bell" :size="42" color="#143d30" @click="goToMessage" />
    </view>

    <view class="main-content">
      <!-- Left Sidebar -->
      <scroll-view scroll-y :show-scrollbar="false" class="sidebar">
        <view
          v-for="cat in categories"
          :key="cat.id"
          class="sidebar-item"
          :class="{ active: activeCatId === cat.id }"
          @tap="activeCatId = cat.id"
        >
          <text class="item-text">{{ cat.name }}</text>
        </view>
      </scroll-view>

      <!-- Right Content -->
      <scroll-view scroll-y :show-scrollbar="false" class="goods-area" @scrolltolower="loadMore">
        <!-- Sub Category Tabs -->
        <view class="sub-tabs-sticky">
          <scroll-view scroll-x class="sub-tabs-scroll" :show-scrollbar="false">
            <view
              v-for="sub in subCategories"
              :key="sub.id"
              class="sub-tab"
              :class="{ active: activeSubId === sub.id }"
              @tap="activeSubId = sub.id"
            >
              {{ sub.name }}
            </view>
          </scroll-view>
        </view>

        <!-- Product Grid -->
        <view class="goods-grid">
          <goods-card @quick="quickId = $event"
            v-for="item in filteredGoods"
            :key="item.id"
            :goods="item"
          />
        </view>

        <view class="load-more">
          <text v-if="loading">加载中...</text>
          <text v-else-if="failed" @tap="fetchGoods()">加载失败，点击重试</text>
          <text v-else-if="noMore">没有更多了</text>
        </view>
      </scroll-view>
    </view>

    <!-- Custom Tab Bar -->
    <custom-tab-bar active-path="pages/category/category" />
    <quick-cart v-if="quickId" :product-id="quickId" @close="quickId = 0" />
  </view>
</template>

<script setup lang="ts">
import { ref, computed, watch } from 'vue';
import { onShow } from '@dcloudio/uni-app';
import GoodsCard from '@/components/goods-card.vue';
import QuickCart from '@/components/quick-cart.vue';
const quickId = ref(0);
import SvgIcon from '@/components/svg-icon.vue';
import CustomTabBar from '@/components/custom-tab-bar.vue';
import { catalogApi } from '@/api/modules/catalog';
import type { CategoryTreeVO, ProductVO } from '@/api/types/catalog';

onShow(() => {
  refresh();
});

async function refresh() {
  await fetchCategories();
  if(!loading.value)await fetchGoods(true);
}

const categories = ref<CategoryTreeVO[]>([]);
const activeCatId = ref(0);
const activeSubId = ref(0);

const goods = ref<ProductVO[]>([]);
const loading = ref(false);
const noMore = ref(false);
const currentPage = ref(1);
const pageSize = 20;

const subCategories = computed(() => {
  const currentCat = categories.value.find(c => c.id === activeCatId.value);
  if (!currentCat) return [{ id: 0, name: '全部商品' }];
  return [{ id: 0, name: '全部商品' }, ...(currentCat.children || [])];
});

const filteredGoods = computed(() => goods.value);

async function fetchCategories() {
  try {
    const catData = await catalogApi.categoryTree();
    categories.value = catData;
    if (catData.length > 0) activeCatId.value = catData[0].id;
  } catch (e) {
    console.error('分类数据获取失败:', e);
  }
}

let generation=0;
const failed=ref(false);
async function fetchGoods(reset = false) {
  if (loading.value && !reset) return;
  const version=++generation;
  failed.value=false;
  if (reset) {
    currentPage.value = 1;
    goods.value = [];
    noMore.value = false;
  }
  if (noMore.value) return;
  loading.value = true;
  try {
    const data = await catalogApi.productPage({
      page: currentPage.value,
      size: pageSize,
      categoryId: activeSubId.value || activeCatId.value || undefined,
    });
    if(version!==generation)return;
    if (reset) {
      goods.value = data.list;
    } else {
      goods.value = [...goods.value, ...data.list];
    }
    if (data.list.length < pageSize) noMore.value = true;
    currentPage.value++;
  } catch (e) {
    if(version===generation)failed.value=true;
  } finally {
    if(version===generation)loading.value = false;
  }
}

watch(activeCatId, () => {
  if (activeSubId.value !== 0) {
    activeSubId.value = 0;
  } else {
    fetchGoods(true);
  }
});

watch(activeSubId, () => {
  fetchGoods(true);
});

function loadMore() {
  fetchGoods();
}

function goToSearch() {
  uni.navigateTo({ url: '/pagesA/search/index' });
}

function goToMessage() {
  uni.navigateTo({ url: '/pagesC/message/index' });
}
</script>

<style lang="scss" scoped>
.category-container {
  height: calc(100vh - var(--window-top, 0px));
  display: flex;
  flex-direction: column;
  background-color: #f5f7f4;
  box-sizing: border-box;
  padding-bottom: calc(128rpx + env(safe-area-inset-bottom));
}

.header-sticky {
  background-color: #ffffff;
  padding: 14rpx 30rpx;
  display: flex;
  align-items: center;
  gap: 22rpx;
  box-shadow: 0 2rpx 8rpx rgba(0,0,0,0.04);
  z-index: 100;

  .brand-area {
    display: flex;
    align-items: center;
    gap: 8rpx;

    .brand-logo {
      width: 48rpx;
      height: 48rpx;
      border-radius: 50%;
    }

    .brand-name {
      font-size: $font-base;
      font-weight: bold;
      color: #00634b;
    }
  }

  .search-box {
    flex: 1;
    height: 78rpx;
    background-color: #f5f7f4;
    border-radius: $radius-pill;
    display: flex;
    align-items: center;
    padding: 0 $space-2;
    gap: $space-1;

    .search-icon {
      font-size: 28rpx;
      color: #66766f;
    }

    .search-placeholder {
      font-size: 24rpx;
      color: #66766f;
    }
  }

  .msg-icon {
    font-size: 40rpx;
    color: #00634b;
  }
}

.main-content {
  flex: 1;
  display: flex;
  overflow: hidden;
}

.sidebar {
  width: 180rpx;
  background-color: $color-bg-card;
  border-right: 2rpx solid rgba($color-divider, 0.3);

  .sidebar-item {
    padding: $space-4 $space-2;
    display: flex;
    align-items: center;
    justify-content: center;
    transition: all 0.2s;

    .item-text {
      font-size: $font-base;
      color: $color-text-secondary;
    }

    &.active {
      background-color: rgba(#00634b, 0.05);
      border-left: 8rpx solid #00634b;

      .item-text {
        font-weight: $weight-semibold;
        color: #00634b;
      }
    }
  }
}

.goods-area {
  flex: 1;
  background-color: #f5f7f4;

  .sub-tabs-sticky {
    position: sticky;
    top: 0;
    z-index: 10;
    background-color: rgba(#f5f7f4, 0.95);
    backdrop-filter: blur(10rpx);
    padding: $space-2 0;
    border-bottom: 2rpx solid rgba($color-divider, 0.1);

    .sub-tabs-scroll {
      white-space: nowrap;
      padding: 0 $space-2;
    }

    .sub-tab {
      display: inline-block;
      padding: 12rpx 22rpx;
      margin-right: $space-2;
      border-radius: $radius-pill;
      background-color: $color-bg-card;
      font-size: 24rpx;
      color: $color-text-secondary;
      transition: all 0.2s;

      &.active {
        background-color: #00634b;
        color: #ffffff;
      }
    }
  }

  .goods-grid {
    display: grid;
    grid-template-columns: repeat(2, minmax(0,1fr));
    gap: $space-2;
    padding: $space-2;
  }

  .load-more {
    padding: $space-4;
    text-align: center;
    font-size: 24rpx;
    color: #66766f;
  }
}
</style>
