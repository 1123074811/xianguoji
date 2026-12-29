<template>
  <view class="pickup-container">
    <view class="search-bar">
      <view class="search-inner">
        <svg-icon name="search" :size="32" color="#757575" />
        <input v-model="keyword" class="search-input" placeholder="搜索附近自提点" />
      </view>
    </view>

    <scroll-view scroll-y class="main-scroll">
      <view v-if="loading" class="empty">正在加载门店…</view>
      <view v-else-if="failed" class="empty" @tap="loadPickupPoints">门店加载失败，点击重试</view>
      <view v-else-if="!filtered.length" class="empty" @tap="keyword=''">
        {{keyword ? '没有匹配门店，点击清空搜索' : '暂无可用自提门店'}}
      </view>
      <view v-else class="pickup-list">
        <view
          v-for="point in filtered"
          :key="point.id"
          class="pickup-card card"
          :class="{ selectable: selectMode }"
          @tap="selectPoint(point)"
        >
          <view class="left-info">
            <text class="name">{{ point.name }}</text>
            <text class="address">{{ point.address }}</text>
            <view class="tags">
              <text v-if="point.businessHours" class="tag distance">{{ point.businessHours }}</text>
              <text v-if="point.statusText" class="tag" :class="{status:point.statusText==='营业中',closed:point.statusText==='休息中'}">{{point.statusText}}</text>
            </view>
          </view>
          <view class="right-actions">
            <view v-if="point.latitude!=null && point.longitude!=null" class="icon-btn" @tap.stop="openMap(point)">
              <svg-icon name="location" :size="40" color="#2E7D32" />
            </view>
            <view class="icon-btn" @tap.stop="uniChat">
              <svg-icon name="chat" :size="40" color="#2E7D32" />
            </view>
          </view>
        </view>
      </view>
    </scroll-view>
  </view>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue';
import { storeStatus } from '@/utils/store-hours';
import { onLoad } from '@dcloudio/uni-app';
import SvgIcon from '@/components/svg-icon.vue';
import { shopApi } from '@/api/modules/shop';
import type { PickupPointVO } from '@/api/types/shop';

const points = ref<PickupPointVO[]>([]);
const loading=ref(true), failed=ref(false);
const keyword=ref('');
const home=ref(false);
const filtered=computed(()=>points.value.filter(x=>(x.name+x.address).includes(keyword.value.trim())).map(x=>({...x, statusText:storeStatus(x.businessHours)})));
const selectMode = ref(false);

onLoad((options: any) => {
  home.value=options?.select==='home';selectMode.value = home.value || options?.select === '1';
});

onMounted(loadPickupPoints);

async function loadPickupPoints() {
  loading.value = true;
  failed.value = false;
  try {
    points.value = await shopApi.pickupPointList();
  } catch (e) {
    console.warn('自提点加载失败', e);
    points.value = [];
    failed.value = true;
  } finally { loading.value = false; }
}

function selectPoint(point: PickupPointVO) {
  if(!selectMode.value)return openMap(point);
  uni.setStorageSync('preferredPoint',point.id);
  if(home.value)return uni.navigateBack();
  const pages = getCurrentPages();
  const prevPage = pages[pages.length - 2] as any;
  if (prevPage?.$vm) {
    prevPage.$vm.selectedPickupPoint = point;
  }
  uni.navigateBack();
}

function uniChat(){uni.navigateTo({url:'/pagesC/chat/index'})}
function openMap(point: PickupPointVO) {
  if (point.latitude == null || point.longitude == null) {
    return uni.showToast({ title: '暂无位置信息', icon: 'none' });
  }
  uni.openLocation({
    latitude: Number(point.latitude),
    longitude: Number(point.longitude),
    name: point.name,
    address: point.address,
  });
}

</script>

<style lang="scss" scoped>
.empty { padding: 72rpx 0; text-align: center; color: #496757; font-size: 27rpx; }
.pickup-container {
  height: calc(100vh - var(--window-top, 0px));
  display: flex;
  flex-direction: column;
  background-color: $color-bg-page;
}

.search-bar {
  padding: $space-3 $space-4;
  background-color: #fff;
  
  .search-inner {
    display: flex;
    align-items: center;
    background-color: #F5F5F5;
    padding: $space-2 $space-3;
    border-radius: $radius-pill;
    gap: $space-2;
    
    .search-input {
      flex: 1;
      font-size: $font-base;
    }
  }
}

.main-scroll {
  flex: 1;
  padding: $space-3 $space-4;
}

.pickup-card {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: $space-4;
  margin-bottom: $space-3;

  .left-info {
    display: flex;
    flex-direction: column;
    gap: $space-2;

    .name {
      font-size: $font-md;
      font-weight: $weight-semibold;
      color: $color-text-primary;
    }

    .address {
      font-size: $font-sm;
      color: $color-text-secondary;
    }

    .tags {
      display: flex;
      gap: $space-2;

      .tag {
        color: #57665e;
        font-size: $font-xs;
        padding: 4rpx 12rpx;
        border-radius: 4rpx;
        
        &.distance {
          background-color: #E8F5E9;
          color: #2E7D32;
        }
        &.status {
          background-color: #FFF3E0;
          color: #985000;
        }
        &.closed {
          background-color: #FFEBEE;
          color: #C62828;
        }
      }
    }
  }

  .right-actions {
    display: flex;
    flex-direction: column;
    gap: $space-3;
    border-left: 1px solid $color-divider;
    padding-left: $space-4;

    .icon-btn {
      width: 64rpx;
      height: 64rpx;
      border-radius: 50%;
      background-color: #F5F5F5;
      display: flex;
      align-items: center;
      justify-content: center;
    }
  }
}
</style>