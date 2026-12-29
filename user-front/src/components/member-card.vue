<template>
  <view class="orchard-pass" :class="{gold, compact}">
    <view class="fruit"></view>
    <view class="over">XIANGUOJI　 /　 {{gold?'POINTS':'MEMBER'}}</view>
    <view class="headline">{{ !info ? '鲜果会员' : gold ? info.points+' 积分' : level(info.growth,info.levels) }}</view>
    <template v-if="info && !gold">
      <view>成长值　{{info.growth}} / {{nextLevel(info.growth,info.levels)}}</view>
      <view class="track"><view :style="{width:Math.min(100,100*info.growth/nextLevel(info.growth,info.levels))+'%'}"></view></view>
      <view>{{ info.growth>=nextLevel(info.growth,info.levels)?'已达最高等级':'再积 '+(nextLevel(info.growth,info.levels)-info.growth)+' 成长值升级' }}　›</view>
    </template>
    <view v-else>{{info ? level(info.growth,info.levels)+' · 兑换不扣成长值':signedIn?'查看积分与成长权益　›':'登录查看积分与成长权益　›'}}</view>
  </view>
</template>
<script setup lang="ts">
import {level,nextLevel,type Membership} from '@/api/modules/buyer';
defineProps<{info?:Membership|null;gold?:boolean;compact?:boolean;signedIn?:boolean}>();
</script>
<style scoped>
.orchard-pass{border-radius:42rpx;padding:38rpx;position:relative;overflow:hidden;background:linear-gradient(115deg,#064534,#1e775a);color:#ecfff2;font-size:24rpx;line-height:1.55}
.orchard-pass:before{content:'';position:absolute;inset:0;background:repeating-radial-gradient(ellipse at 115% -10%,transparent 0 22rpx,#ffffff18 24rpx,transparent 26rpx)}
.over{font:700 20rpx Arial;letter-spacing:4rpx}.headline{font-size:50rpx;font-weight:700;color:#ffeec7;margin:9rpx 0}.track{height:10rpx;background:#ffffff52;margin:15rpx 0;border-radius:10rpx;position:relative}.track view{height:100%;background:#ffd990;border-radius:10rpx}
.fruit{position:absolute;right:-10rpx;top:2rpx;width:220rpx;height:220rpx;background:url('/static/orchard/fruit.webp') 50% 100% / 300% 200%}
.gold{background:linear-gradient(130deg,#fff0c8,#ffcf7d);color:#684019}.gold .headline{color:#684019}.gold .fruit{background-position:0 100%}
.compact {border-radius:0;padding:28rpx 32rpx;background:linear-gradient(108deg,#064737,#117158);font-size:23rpx}
.compact .headline {font-size:43rpx;line-height:1.25;margin:12rpx 0}
.compact .track {width:61%;height:8rpx;margin:12rpx 0}
.compact .fruit {width:235rpx;height:235rpx;right:0;top:50%;transform:translateY(-50%)}
.compact .over {font-size:18rpx;letter-spacing:3rpx;color:#d1ecdf}
</style>