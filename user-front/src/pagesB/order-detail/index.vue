<template>
  <view class="detail-container">
    <scroll-view scroll-y class="main-scroll">
      <view v-if="failed" class="card refund-detail" @tap="refreshOrder">订单加载失败，点击重试</view>
      <view v-else-if="!order" class="card refund-detail">正在加载订单…</view>
      <!-- Status Card -->
      <view class="status-card card" v-if="order">
        <view class="top">
          <view class="status-info">
            <text class="label">订单状态</text>
            <text class="status-text">{{ statusText(order?.status) }}</text>
          </view>
        </view>
        <view v-if="isGrouping" class="group-status">
          <view class="avatar-stack">
            <image
              v-for="p in (order.groupBuyInstance?.participants || []).slice(0, 4)"
              :key="p.userId"
              :src="p.avatar ? resolveImageUrl(p.avatar) : '/static/images/default-avatar.png'"
              mode="aspectFill"
              class="group-avatar"
            />
          </view>
          <text class="group-text">{{ order.groupBuyInstance?.currentSize || 0 }}/{{ order.groupBuyInstance?.targetSize || 0 }} 人已参团</text>
          <text class="group-countdown">剩余 {{ groupCountdown }}</text>
        </view>
        <text v-else-if="order.groupBuyInstance?.status===3 && order.status === 8" class="refund-tip">拼团失败，退款已完成</text>
      </view>

      <view v-if="order?.deliveryType===2" class="card refund-detail">
        <view class="green">到店自提　{{order.pickupPoint?.name || '请联系客服核对原门店'}}</view>
        <view>{{order.pickupPoint?.address}}</view>
      </view>
      <view v-else-if="order?.deliveryType===1" class="card refund-detail">
        <view class="green">同城配送　{{order.deliveryTime || '尽快配送'}}</view>
        <view>{{order.consigneeAddress}}</view>
        <view v-if="order.deliveredAt">出发时间　{{order.deliveredAt.replace('T',' ')}}</view>
        <view v-if="order.delivery?.eta">预计送达　{{order.delivery.eta}}</view>
        <view class="green" v-if="order.courierPhone" @tap="callCourier">联系配送员　{{order.courierName}} {{order.courierPhone}}</view>
        <view v-if="order.delivery?.signedAt">{{order.delivery.signedBy==='buyer'?'买家确认收货':'商家确认送达'}}　{{order.delivery.signedAt.replace('T',' ')}}</view>
        <view class="green" v-if="order.delivery?.proof" @tap="showProof">查看交付凭证 ›</view>
      </view>
      <view v-if="order && (order.status===3 || order.status===4)" class="card refund-detail">
        <view v-if="order.status===4 && order.pickupCode">到店出示自提码　<text class="pickup-code">{{order.pickupCode}}</text></view>
        <view v-if="order.updates?.[0]?.requested">已提交，等待商家回复</view>
        <view v-else class="green" @tap="requestChange">{{order.status===4?'申请自提改约':'反馈配送异常'}} ›</view>
      </view>
      <view v-if="order?.updates?.length" class="card refund-detail">
        <view v-for="(event,i) in order.updates" :key="i">{{event.note}}<view class="event-time">{{event.time.replace('T',' ')}}</view></view>
      </view>
      <!-- Goods List -->
      <view class="goods-card card" v-if="order">
        <view class="goods-list">
          <view v-for="item in order.items" :key="item.skuId" class="goods-item">
            <image :src="resolveImageUrl(item.image)" mode="aspectFill" class="goods-img" />
            <view class="info">
              <view class="top">
                <text class="name">{{ item.productName }}</text>
                <text class="specs">{{ item.specName }}</text>
              </view>
              <view class="bottom">
                <text class="price">¥{{ item.price }}</text>
                <text class="count">x {{ item.quantity }}</text>
              </view>
            </view>
          </view>
        </view>
        <view class="summary">
          <view class="row">
            <text class="label">商品总额</text>
            <text class="value">¥{{ order.goodsAmount }}</text>
          </view>
          <view class="row">
            <text class="label">运费</text>
            <text class="value">¥{{ order.deliveryFee }}</text>
          </view>
          <view class="row" v-if="Number(order.discountAmount) > 0">
            <text class="label">优惠</text>
            <text class="value discount">-¥{{ order.discountAmount }}</text>
          </view>
          <view class="row" v-if="Number(order.couponAmount) > 0">
            <text class="label">优惠券</text>
            <text class="value discount">-¥{{ order.couponAmount }}</text>
          </view>
          <view class="row total">
            <text class="label">{{order.payStatus===0?'订单金额':'实付款'}}</text>
            <text class="value">¥{{ order.payAmount }}</text>
          </view>
        </view>
      </view>

      <view v-if="order" class="card" style="text-align:center;color:#28783e;font-weight:600" @tap="consultOrder">咨询此订单</view>
      <view v-if="order?.refundNo" class="card refund-detail">
        <view>{{order.refundStatus===3?'已退款':order.refundStatus===2?'退款被拒绝':order.refundStatus===1?'已批准，等待退款确认':'售后审核中'}}　¥{{order.refundAmount}}</view>
        <view>{{order.refundReason}}</view>
        <view v-if="order.rejectReason">驳回原因 · {{order.rejectReason}}</view>
        <view v-if="order.refundStatus===2" class="green" @tap="handleRefund">补充凭证并申请复核 ›</view>
      </view>
      <view class="card refund-detail" v-if="order?.afterSales && order.afterSales.length>1">
        <view class="heading">退款记录</view>
        <view v-for="r in order.afterSales" :key="r.refundNo">{{r.reason}} · ¥{{r.amount}}　{{r.status===3?'已退':r.status===2?'已驳回':'处理中'}} {{r.rejectReason||''}}</view>
      </view>
      <view class="card refund-detail" v-for="r in order?.replacements" :key="r.id">
        <view class="heading">{{r.kind==='replace'?'换货':'补发'}} × {{r.quantity}}　{{states[r.state]}}</view>
        <view>{{r.reason}}</view><view v-if="r.reply">{{r.reply}}</view>
        <view v-if="r.state==='sent'" class="green" @tap="received(r.id)">确认收到商品 ›</view>
      </view>
      <view v-if="order?.status===5" class="card refund-detail green" @tap="reviewPage">评价商品与追评 ›</view>
      <view v-if="order?.payStatus" class="card refund-detail green" @tap="openBuyer('bills')">支付记录与发票 ›</view>
      <!-- Order Info -->
      <view class="info-card card" v-if="order">
        <view class="row">
          <text class="label">订单编号</text>
          <text class="value">{{ order.orderNo }}</text>
        </view>
        <view class="row">
          <text class="label">下单时间</text>
          <text class="value">{{ order.createdAt }}</text>
        </view>
        <view class="row" v-if="order.finishedAt">
          <text>完成时间</text><text class="value">{{ order.finishedAt }}</text>
        </view>
        <view class="row" v-if="order.payTime">
          <text class="label">支付时间</text>
          <text class="value">{{ order.payTime }}</text>
        </view>
      </view>
      <view style="height:calc(160rpx + env(safe-area-inset-bottom))" />
    </scroll-view>

    <view v-if="order?.status === 0" class="bottom-bar">
      <button class="action-btn primary" @tap="continuePayment">继续付款</button>
    </view>
    <view class="bottom-bar" v-if="order && order.payStatus === 1 && order.status >= 1 && order.status <= 5 && !isGrouping && (order.status!==5 || canAfterSale)">
      <button class="action-btn outline" :disabled="submittingRefund" @tap="handleRefund">申请售后</button>
      <button v-if="order.status === 3" class="action-btn primary" @tap="handleConfirm">确认收货</button>
    </view>
    <view v-if="dialog && order" class="shade" @tap.self="dialog=false">
      <scroll-view scroll-y class="refund-sheet">
        <view class="heading">{{order.refundStatus===2?'申请复核':'申请售后'}}<text @tap="dialog=false">关闭</text></view>
        <view class="options" v-if="order.status===5">
          <text v-if="whole" :class="{chosen:!partial}" @tap="mode='refund';partial=false">整单退款</text>
          <text v-for="op in choices" :key="op.id" :class="{chosen:partial && mode===op.id}" @tap="partial=true;mode=op.id">{{op.label}}</text>
        </view>
        <template v-if="partial">
          <view v-for="(x,i) in order.items" :key="x.id" class="part" :class="{chosen:index===i}" @tap="(x.availableQuantity??x.quantity)>0 && selectItem(i)">{{x.productName}}　{{x.specName}} · 可申请 {{x.availableQuantity??x.quantity}} 件</view>
          <view class="heading">申请数量 <text @tap="count=Math.max(1,count-1)">－</text>{{count}}<text @tap="count=Math.min(order.items[index].availableQuantity??order.items[index].quantity,count+1)">＋</text></view>
        </template>
        <view class="options"><text v-for="x in reasons" :key="x" :class="{chosen:reason===x}" @tap="reason=x">{{x}}</text></view>
        <textarea v-model="description" maxlength="100" placeholder="问题说明（可选）" />
        <view class="options" v-if="mode==='refund'"><image v-for="(img,i) in images" :key="i" :src="resolveImageUrl(img)" @tap="images.splice(i,1)" />
          <text v-if="images.length<5" @tap="upload">{{uploading?'上传中…':'＋ 添加凭证'}}</text></view>
        <view class="hint">{{mode==='refund'?'部分退款按商品实付比例向下取分，运费除外。点击图片可移除。':'商家核对后回复交付安排。换货时请保留原商品。'}}</view>
        <view class="heading">{{mode==='refund'?'申请 ¥'+amount:'提交补换货'}} <button :disabled="uploading||submittingRefund" @tap="submit">提交申请</button></view>
      </scroll-view>
    </view>
  </view>
</template>

<script setup lang="ts">
import { computed, ref, onMounted, onUnmounted } from 'vue';
import { onLoad, onShow } from '@dcloudio/uni-app';
import { orderApi } from '@/api/modules/order';
import { resolveImageUrl } from '@/utils/image';
import type { OrderVO } from '@/api/types/order';

const STATUS_MAP: Record<number, string> = {
  0: '待付款', 1: '待接单', 2: '备货中', 3: '配送中', 4: '待自提', 5: '已完成', 6: '已取消', 7: '退款中', 8: '已退款',
};
function continuePayment() {
  uni.navigateTo({ url: '/pagesB/cashier/index?orderNo=' + orderNo.value });
}
function statusText(s?: number) {
  if (order.value?.payMethod === 'OFFLINE' && !order.value.payStatus && order.value.status < 5)
    return STATUS_MAP[order.value.status] + (order.value.deliveryType === 2 ? ' · 到店付款' : ' · 货到付款');
  if (isGrouping.value) return order.value?.payStatus===1?'已付款，等待成团':'待付款，拼团中';
  return STATUS_MAP[s ?? -1] || '未知';
}

const order = ref<OrderVO | null>(null);
const orderNo = ref('');
function consultOrder() {
  uni.navigateTo({url: '/pagesC/chat/index?orderNo=' + encodeURIComponent(orderNo.value)});
}
const now = ref(Date.now());
let timer: any = null;

const isGrouping = computed(() => !!order.value?.groupBuyInstanceId && order.value?.groupBuyInstance?.status === 1 && [0,1].includes(order.value.status));

const groupCountdown = computed(() => {
  const expireAt = order.value?.groupBuyInstance?.expireAt;
  if (!expireAt) return '--';
  const diff = new Date(expireAt.replace(' ', 'T')).getTime() - now.value;
  if (diff <= 0) return '等待退款';
  const h = Math.floor(diff / 3600_000);
  const m = Math.floor((diff % 3600_000) / 60_000);
  if (h > 0) return `${h}时${m}分`;
  return `${Math.max(1, m)}分`;
});

const failed = ref(false);
onLoad(options => { orderNo.value = options?.orderNo || ''; });
onShow(refreshOrder);
async function refreshOrder() {
  failed.value = false;
  try {
    if (!orderNo.value) throw new Error('缺少订单号');
    order.value = await orderApi.detail(orderNo.value);
  } catch {
    failed.value = true;
    order.value = null;
  }
}

onMounted(() => {
  timer = setInterval(() => { now.value = Date.now(); }, 1000);
});

onUnmounted(() => {
  if (timer) clearInterval(timer);
});

async function handleConfirm() {
  if (!order.value) return;
  uni.showModal({
    title: '确认收货',
    content: '确认已收到该订单的所有商品？',
    success: async (res) => {
      if (res.confirm) {
        try {
          await orderApi.confirm(order.value!.orderNo);
          uni.showToast({ title: '已确认收货', icon: 'success' });
          order.value = await orderApi.detail(order.value!.orderNo);
        } catch (e) { console.warn(e); }
      }
    }
  });
}

const submittingRefund = ref(false);
import {openBuyer,postBuyer} from '@/api/modules/buyer';
import {uploadImage} from '@/api/modules/upload';
const dialog=ref(false),partial=ref(false),index=ref(0),count=ref(1),description=ref(''),uploading=ref(false);
const images=ref<string[]>([]);
const reasons=['坏果破损','漏发少件','与描述不符','不再需要','其他'];
const reason=ref(reasons[0]);
const cents=(x:string)=>Math.round(Number(x)*100);
const amount=computed(()=>{
 const o=order.value;
 if(!o)return '0';
 if(!partial.value)return Number(o.payAmount).toFixed(2);
 const n=Math.floor(cents(o.items[index.value].price)*count.value*(cents(o.payAmount)-cents(o.deliveryFee))/cents(o.goodsAmount));
 return (n/100).toFixed(2);
});
function reviewPage(){uni.navigateTo({url:'/pagesC/evaluation/index'})}
const choices=[{id:'refund',label:'部分退款'},{id:'resend',label:'补发'},{id:'replace',label:'换货'}];
const states:Record<string,string>={pending:'等待商家处理',sent:'已发出',received:'已收货',rejected:'已驳回'};
const mode=ref('refund');
const canAfterSale=computed(()=>order.value?.items.some(x=>(x.availableQuantity??x.quantity)>0));
const whole=computed(()=>!order.value?.afterSales?.some(x=>x.status===3) && !order.value?.replacements?.some(x=>x.state!=='rejected'));
function selectItem(i:number){index.value=i;count.value=1}
function callCourier(){if(order.value?.courierPhone)uni.makePhoneCall({phoneNumber:order.value.courierPhone})}
function showProof(){if(order.value?.delivery?.proof)uni.previewImage({urls:[resolveImageUrl(order.value.delivery.proof)]})}
function received(id:number){
 uni.showModal({title:'确认已收到补换商品？',success:async r=>{
  if(r.confirm)try{await postBuyer('received/'+id);await refreshOrder()}catch{}
 }});
}
function handleRefund(){
 if(!order.value||submittingRefund.value)return;
 mode.value='refund';partial.value=!whole.value;
 selectItem(Math.max(0,order.value.items.findIndex(x=>(x.availableQuantity??x.quantity)>0)));
 dialog.value=true;
}
function upload(){
 if(uploading.value)return;
 uni.chooseImage({count:5-images.value.length,success:async res=>{
  uploading.value=true;
  try{for(const path of res.tempFilePaths as string[])images.value.push(await uploadImage(path))}
  catch{uni.showToast({title:'上传失败，请重试',icon:'none'})}
  finally{uploading.value=false}
 }})
}
async function submit(){
 const o=order.value;
 if(!o||submittingRefund.value||uploading.value||o.status===7)return;
 submittingRefund.value=true;
 try{
  if(mode.value!=='refund'){
    await postBuyer('replacement/'+o.orderNo,{itemId:o.items[index.value].id,quantity:count.value,kind:mode.value,reason:reason.value+' '+description.value});
  }else await orderApi.submitRefund({orderNo:o.orderNo,type:1,images:images.value,
   reason:(o.refundStatus===2?'复核 · ':'')+reason.value+' '+description.value,
   ...(partial.value?{orderItemId:o.items[index.value].id,quantity:count.value}:{})});
  dialog.value=false;
  if(mode.value==='refund')o.status=7;
  description.value='';images.value=[];
  order.value=await orderApi.detail(o.orderNo);
 }catch{}finally{submittingRefund.value=false}
}
function requestChange() {
  const o = order.value;
  if (!o) return;
  uni.showModal({
    title: o.status === 4 ? '申请自提改约' : '反馈配送异常',
    editable: true,
    placeholderText: o.status === 4 ? '希望改到哪一天、几点？以商家回复为准' : '请说明情况，方便商家处理',
    async success(result) {
      if (!result.confirm) return;
      const text = result.content?.trim();
      if (!text || text.length > 180) return uni.showToast({title:'请填写 1 至 180 字',icon:'none'});
      try {
        await orderApi.fulfillment(o.orderNo, text);
        order.value = await orderApi.detail(o.orderNo);
      } catch { /* 请求层展示错误 */ }
    }
  });
}
</script>

<style lang="scss" scoped>
.detail-container {
  height: calc(100vh - var(--window-top, 0px));
  display: flex;
  flex-direction: column;
  background-color: $color-bg-page;
}

.main-scroll {
  flex: 1;
  min-height: 0;
  box-sizing: border-box;
  overflow: hidden;
  padding: $space-4;
}

.status-card {
  .top {
    display: flex;
    justify-content: space-between;
    align-items: flex-end;
    margin-bottom: $space-5;

    .status-info {
      display: flex;
      flex-direction: column;
      .label { font-size: $font-xs; color: $color-text-secondary; }
      .status-text { font-size: 40rpx; font-weight: bold; color: $color-primary; }
    }

    .eta { font-size: $font-sm; color: $color-primary; font-weight: $weight-medium; }
  }

  .steps {
    position: relative;
    display: flex;
    justify-content: space-between;
    padding: 0 $space-2;

    .step-item {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: $space-1;
      z-index: 2;

      .dot {
        width: 16rpx;
        height: 16rpx;
        border-radius: 50%;
        background-color: $color-divider;
      }

      .step-label { font-size: 20rpx; color: $color-text-placeholder; }

      &.active {
        .dot { background-color: $color-primary; }
        .step-label { color: $color-primary; font-weight: bold; }
      }

      &.current {
        .dot { 
          width: 20rpx; 
          height: 20rpx; 
          background-color: $color-primary;
          box-shadow: 0 0 0 8rpx rgba($color-primary, 0.2);
        }
        .step-label { color: $color-primary; font-weight: bold; }
      }
    }

    .line-bg {
      position: absolute;
      top: 10rpx;
      left: $space-5;
      right: $space-5;
      height: 2rpx;
      background-color: $color-divider;
      z-index: 1;
    }

    .line-active {
      position: absolute;
      top: 10rpx;
      left: $space-5;
      height: 2rpx;
      background-color: $color-primary;
      z-index: 1;
    }
  }
}

.goods-card {
  .goods-list {
    display: flex;
    flex-direction: column;
    gap: $space-4;
    margin-bottom: $space-5;
  }

  .goods-item {
    display: flex;
    gap: $space-3;
    .goods-img { width: 160rpx; height: 160rpx; border-radius: $radius-sm; background-color: $color-bg-page; }
    .info {
      flex: 1;
      display: flex;
      flex-direction: column;
      justify-content: space-between;
      .top {
        .name { font-size: $font-base; font-weight: bold; }
        .specs { display:block; margin-top:8rpx; font-size: $font-xs; color: $color-text-placeholder; }
      }
      .bottom {
        display: flex;
        justify-content: space-between;
        .price { font-size: $font-base; font-weight: bold; color: $color-primary; }
        .count { font-size: $font-xs; color: $color-text-placeholder; }
      }
    }
  }

  .summary {
    border-top: 2rpx solid rgba($color-divider, 0.3);
    padding-top: $space-4;
    display: flex;
    flex-direction: column;
    gap: $space-2;

    .row {
      display: flex;
      justify-content: space-between;
      .label { font-size: $font-sm; color: $color-text-secondary; }
      .value { font-size: $font-sm; color: $color-text-primary; }
      &.total {
        margin-top: $space-2;
        .label { font-size: $font-base; font-weight: bold; color: $color-text-primary; }
        .value { font-size: $font-lg; font-weight: bold; color: $color-primary; }
      }
    }
  }
}

.info-card {
  .row {
    display: flex;
    justify-content: space-between;
    margin-bottom: $space-3;
    &:last-child { margin-bottom: 0; }
    .label { font-size: $font-sm; color: $color-text-secondary; }
    .value { font-size: $font-sm; color: $color-text-primary; }
  }
}

.bottom-bar {
  position: fixed;
  bottom: 0;
  left: 0;
  right: 0;
  height: 112rpx;
  background-color: #ffffff;
  display: flex;
  justify-content: flex-end;
  align-items: center;
  padding: 0 $space-4;
  gap: $space-3;
  box-shadow: 0 -2rpx 16rpx rgba(0,0,0,0.04);
  z-index: 100;
  @include safe-area-bottom;

  .action-btn {
    height: 80rpx;
    padding: 0 $space-5;
    border-radius: $radius-pill;
    font-size: $font-base;
    font-weight: $weight-semibold;
    display: flex;
    align-items: center;
    justify-content: center;
    &::after { border: none; }

    &.outline {
      background-color: transparent;
      border: 2rpx solid $color-divider;
      color: $color-text-secondary;
    }

    &.primary {
      background-color: $color-primary;
      color: #ffffff;
    }
  }
}
.shade{position:fixed;inset:0;background:#112c2566;z-index:1001;display:flex;align-items:flex-end}
.pickup-code{font-size:40rpx;letter-spacing:5rpx;font-weight:700;color:#00654b}.event-time{font-size:23rpx;color:#67766f;margin:8rpx 0 18rpx}
.refund-sheet{background:white;border-radius:42rpx 42rpx 0 0;max-height:86vh;padding:36rpx 34rpx calc(36rpx + env(safe-area-inset-bottom));box-sizing:border-box;color:#18392f;font-size:28rpx}
.heading,.options{display:flex;align-items:center;gap:16rpx;margin:18rpx 0}.heading{justify-content:space-between;font-weight:700;font-size:32rpx}.heading text,.green{color:#00654b}
.heading button{margin:0;background:#00654b;color:white;border-radius:50rpx;font-size:28rpx;padding:8rpx 40rpx}
.options{flex-wrap:wrap}.options text,.part,textarea{border-radius:20rpx;background:#f2f6f3;padding:16rpx 22rpx;font-size:25rpx}.options image{height:100rpx;width:100rpx}.part{margin-bottom:10rpx}
.options .chosen,.chosen{color:#03664b;background:#e4f6e9;box-shadow:inset 0 0 0 1px #00654b}
textarea{height:96rpx;box-sizing:border-box;width:100%}.hint{color:#667c72;font-size:23rpx}.refund-detail{padding:30rpx;line-height:1.8;font-size:28rpx;overflow-wrap:anywhere}
</style>

