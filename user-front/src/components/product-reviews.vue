<template>
  <view class="reviews-section">
    <view class="reviews-header">
      <text class="reviews-title">用户评价 ({{ summary.totalCount }})</text>
      <view v-if="summary.totalCount" class="reviews-score">
        <text v-if="summary.avgRating != null" class="score-num">{{ summary.avgRating }}</text>
        <svg-icon v-if="summary.avgRating != null" name="star" :size="26" color="#ED951F" />
        <text class="satisfaction">满意度 {{ Math.round(summary.goodCount / summary.totalCount * 100) }}%</text>
      </view>
    </view>
    <view v-for="review in visible" :key="review.id" class="review-card">
      <view class="review-top">
        <view class="avatar">
          {{ review.initial }}
          <image v-if="review.avatar" class="avatar-img" :src="review.avatar" mode="aspectFill"
            :class="{ ready: loadedAvatars[review.id] }" @load="loadedAvatars[review.id] = true" />
        </view>
        <view class="user-info">
          <text class="username">{{ review.name }}</text>
          <view class="stars" :aria-label="review.rating + ' 星'">
            <svg-icon v-for="n in 5" :key="n" name="star" :size="24"
              :color="n <= review.rating ? '#ED951F' : '#DFE3E1'" />
          </view>
        </view>
        <text class="review-time">{{ review.date }}</text>
      </view>
      <text v-if="review.content" class="review-content">{{ review.content }}</text>
      <view v-if="review.photos.length" class="photos">
        <image v-for="(url, i) in review.photos" :key="i" class="photo" :src="url"
          mode="aspectFill" lazy-load @tap="preview(url, review.photos)" />
      </view>
      <view v-if="review.followup" class="followup"><text class="label">追评</text>{{ review.followup }}</view>
      <view v-if="review.merchantReply" class="reply"><text class="label">商家回复</text>{{ review.merchantReply }}</view>
    </view>
    <view v-if="loading" class="status">正在加载评价…</view>
    <button v-else-if="failed" class="more" @tap="load">评价加载失败，点击重试</button>
    <view v-else-if="!rows.length" class="status">暂无评价</view>
    <view v-else class="actions">
      <button v-if="visible.length < total" class="more" @tap="load">查看更多评价 ({{ total - visible.length }})</button>
      <button v-if="visible.length > pageSize" class="more" @tap="collapsed = true">收起评价</button>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { reviewApi } from '@/api/modules/review';
import type { ReviewVO, ReviewSummaryVO } from '@/api/types/review';
import { resolveImageUrl } from '@/utils/image';
import SvgIcon from '@/components/svg-icon.vue';

const props = defineProps<{ productId: number; summary: ReviewSummaryVO }>();
const pageSize = 3;
const rows = ref<ReviewVO[]>([]);
const total = ref(props.summary.totalCount);
const collapsed = ref(false);
const loading = ref(false);
const failed = ref(false);
const loadedAvatars = ref<Record<number, boolean>>({});
let nextPage = 1;

const visible = computed(() => (collapsed.value ? rows.value.slice(0, pageSize) : rows.value).map(row => {
  const anonymous = row.isAnonymous === 1;
  const name = anonymous ? '匿名用户' : row.userName?.trim() || '用户';
  return {
    ...row, name, initial: Array.from(name)[0],
    avatar: anonymous ? '' : resolveImageUrl(row.userAvatar),
    date: row.createdAt?.split(/[T ]/)[0] || '',
    photos: (row.images || []).map(resolveImageUrl).filter(Boolean),
  };
}));

function preview(current: string, urls: string[]) {
  uni.previewImage({ current, urls });
}

async function load() {
  if (loading.value) return;
  if (collapsed.value) {
    collapsed.value = false;
    return;
  }
  loading.value = true;
  failed.value = false;
  try {
    const page = await reviewApi.productReviews(props.productId, { page: nextPage, size: pageSize });
    const seen = new Set(rows.value.map(row => row.id));
    rows.value.push(...page.list.filter(row => !seen.has(row.id)));
    total.value = page.list.length < pageSize ? rows.value.length : page.total;
    nextPage++;
  } catch {
    failed.value = true;
  } finally {
    loading.value = false;
  }
}

onMounted(() => { if (total.value) load(); });
</script>

<style lang="scss" scoped>
.reviews-section { padding: $space-4; }
.reviews-header, .reviews-score, .review-top, .stars, .actions {
  display: flex;
  align-items: center;
}
.reviews-header { justify-content: space-between; gap: $space-2; flex-wrap: wrap; }
.reviews-title { font-size: $font-lg; font-weight: $weight-semibold; }
.reviews-score { gap: 6rpx; white-space: nowrap; }
.score-num { color: $color-primary; font-size: $font-md; font-weight: bold; }
.satisfaction, .review-time { font-size: 23rpx; color: #68736f; }
.satisfaction { margin-left: $space-1; }
.review-card {
  margin-top: $space-3;
  padding: 28rpx;
  border-radius: 24rpx;
  background: #fff;
  box-shadow: $shadow-card;
  color: $color-text-primary;
  font-size: $font-base;
  line-height: 1.6;
  overflow-wrap: anywhere;
  word-break: break-word;
}
.review-top { gap: 18rpx; }
.avatar {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
  width: 72rpx;
  height: 72rpx;
  border-radius: 50%;
  overflow: hidden;
  background: #eaf4ef;
  color: #00654b;
  font-weight: $weight-semibold;
}
.avatar-img {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: #eaf4ef;
  opacity: 0;
}
.avatar-img.ready { opacity: 1; }
.user-info { flex: 1; min-width: 0; }
.username {
  display: block;
  font-weight: $weight-semibold;
  line-height: 1.4;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.stars { gap: 3rpx; margin-top: 5rpx; }
.review-time { flex: none; white-space: nowrap; }
.review-content, .followup, .reply { display: block; margin-top: 18rpx; white-space: pre-wrap; }
.photos { display: flex; gap: 12rpx; flex-wrap: wrap; margin-top: 18rpx; }
.photo { width: 152rpx; height: 152rpx; border-radius: 14rpx; background: $color-bg-page; }
.reply, .followup { font-size: 26rpx; color: #4f6058; }
.reply { padding: 16rpx 20rpx; background: #f4f7f5; border-radius: 14rpx; }
.label { margin-right: 14rpx; color: #00654b; font-weight: $weight-semibold; }
.actions { justify-content: center; gap: $space-4; }
.status, .more { text-align: center; font-size: 26rpx; line-height: 84rpx; }
.status { color: $color-text-secondary; }
.more {
  padding: 0 $space-2;
  margin: 0;
  background: transparent;
  color: #00654b;
  &::after { border: none; }
}
</style>
