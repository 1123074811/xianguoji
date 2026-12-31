<template>
  <div v-if="order">
    <div v-if="order.groupBuyInstance?.status===1" class="rounded-xl bg-amber-50 p-4 mb-4">拼团尚未成功，暂不可接单。</div>
    <section v-if="order.deliveryType===1 && [2,3,5].includes(order.status)" class="rounded-xl bg-white p-5 mb-4">
      <h3 class="font-bold mb-3">配送与签收</h3>
      <form v-if="order.status!==5" class="flex gap-3 flex-wrap items-center text-sm" @submit.prevent="saveDispatch">
        <input required class="border p-2 rounded" placeholder="配送人" v-model="dispatch.courier" maxlength="20" />
        <input required class="border p-2 rounded" placeholder="联系电话" v-model="dispatch.phone" maxlength="18" />
        <input required class="border p-2 rounded" placeholder="预计送达时间" v-model="dispatch.eta" maxlength="40" />
        <label>交付凭证 <input class="w-48" type="file" accept="image/*" @change="proofFile=($event.target as HTMLInputElement).files?.[0]" /></label>
        <button class="text-primary font-bold" :disabled="sending">{{sending?'保存中…':'保存配送信息'}}</button>
      </form>
      <p v-if="order.delivery?.signedAt">签收时间　{{order.delivery.signedAt}}</p>
      <a v-if="order.delivery?.proof" target="_blank" :href="resolveImageUrl(order.delivery.proof)" class="text-primary">查看凭证</a>
    </section>
    <!-- Breadcrumbs -->
    <nav class="flex items-center gap-2 text-xs text-slate-400 font-medium mb-4">
      <span class="cursor-pointer hover:text-primary" @click="$router.push('/orders')">订单管理</span>
      <span class="material-symbols-outlined text-sm">chevron_right</span>
      <span class="text-slate-600">订单详情 {{ order.orderNo }}</span>
    </nav>

    <!-- Order Progress -->
    <div class="bg-white border border-slate-200 rounded-xl p-6 mb-gutter">
      <div class="flex items-center justify-between mb-6">
        <h2 class="font-h3 text-h3 text-slate-900">订单进度</h2>
        <span class="inline-flex items-center px-3 py-1 rounded-full text-xs font-bold border" :class="statusBadge(order.status).cls">
          {{ statusBadge(order.status).label }}
        </span>
      </div>
      <div v-for="(event,i) in order.updates" :key="i" class="my-2 text-sm break-all">
        {{event.time}}　{{event.note}}
      </div>
      <PopInput v-if="order.status===3 || order.status===4" title="更新履约安排" message="说明处理结果，注明补送或改约后的时间，用户会收到站内信。" placeholder="请输入处理说明" confirm-text="通知用户" @confirm="replyRequest">
        <button class="text-primary py-2">{{order.status===4?'自提改约与逾期处理':'配送异常与补送处理'}} ›</button>
      </PopInput>
      <div v-if="order.status===5 && order.refundStatus===3">已部分退款 ¥{{order.refundAmount}}</div>
      <div v-if="order.status >= 6" class="text-sm text-slate-600">
        <template v-if="order.status === 7">
          <p>申请退款 ¥{{ order.refundAmount }} · 退款单号 {{ order.refundNo || '暂无' }}</p>
          <div class="flex gap-2"><a v-for="img in order.refundImages" :key="img" :href="resolveImageUrl(img)" target="_blank" rel="noopener noreferrer"><img :src="resolveImageUrl(img)" class="w-16 h-16 object-cover" alt="售后凭证" /></a></div>
          <p class="mt-2">申请原因 {{ order.refundReason || '未填写' }}</p>
        </template>
        <p v-else-if="order.status === 8">已退款 ¥{{ order.payAmount }}</p>
        <p v-else>{{ order.cancelReason || '订单已取消' }}</p>
      </div>
      <div v-else class="flex items-start justify-between overflow-x-auto">
        <div v-for="(step, i) in progressSteps" :key="i" class="flex-1 flex items-start min-w-[112px]">
          <div class="flex flex-col items-center flex-1">
            <div class="w-10 h-10 rounded-full flex items-center justify-center text-sm font-bold"
              :class="step.completed ? 'bg-primary text-white' : step.current ? 'bg-primary/20 text-primary border-2 border-primary' : 'bg-slate-100 text-slate-400'">
              <span v-if="step.completed" class="material-symbols-outlined text-lg">check</span>
              <span v-else>{{ i + 1 }}</span>
            </div>
            <span class="text-xs font-medium mt-2" :class="step.completed || step.current ? 'text-primary' : 'text-slate-400'">{{ step.label }}</span>
            <span class="text-[11px] text-slate-500 whitespace-nowrap" :title="step.time ? orderTime(step.time) : ''">{{ step.time ? orderTime(step.time).slice(5,16) : '' }}</span>
          </div>
          <div v-if="i < progressSteps.length - 1" class="h-0.5 flex-1 mt-5 mx-2" :class="step.completed ? 'bg-primary' : 'bg-slate-200'"></div>
        </div>
      </div>
    </div>

    <!-- Info Cards -->
    <div class="grid grid-cols-1 md:grid-cols-3 gap-gutter mb-gutter">
      <div class="bg-white border border-slate-200 rounded-xl p-6">
        <h3 class="font-label-bold text-slate-900 mb-4">{{ order.deliveryType===2?'自提门店':'客户信息' }}</h3>
        <div v-if="order.deliveryType===2" class="space-y-3 text-sm">
          <p>{{order.pickupPoint?.name || '请核对原自提门店'}}</p>
          <p>{{order.pickupPoint?.address}}</p>
          <p v-if="order.status===4" class="text-primary">到店时请核对用户出示的自提码</p>
        </div>
        <div v-else class="space-y-3 text-sm">
          <div class="flex justify-between"><span class="text-slate-500">姓名</span><span class="font-medium">{{ order.consignee }}</span></div>
          <div class="flex justify-between"><span class="text-slate-500">电话</span><span class="font-medium">{{ order.consigneePhone }}</span></div>
          <div class="flex justify-between"><span class="text-slate-500">地址</span><span class="font-medium text-right max-w-[180px]">{{ order.consigneeAddress }}</span></div>
        </div>
      </div>

      <div class="bg-white border border-slate-200 rounded-xl p-6">
        <h3 class="font-label-bold text-slate-900 mb-4">配送信息</h3>
        <div class="space-y-3 text-sm">
          <div class="flex justify-between"><span class="text-slate-500">方式</span><span class="font-medium">{{ order.deliveryType === 1 ? '🚚 商家配送' : '🏠 到店自提' }}</span></div>
          <div v-if="order.deliveryTime" class="flex justify-between"><span class="text-slate-500">时段</span><span class="font-medium">{{ order.deliveryTime }}</span></div>
        </div>
      </div>

      <div class="bg-white border border-slate-200 rounded-xl p-6">
        <h3 class="font-label-bold text-slate-900 mb-4">订单信息</h3>
        <div class="space-y-3 text-sm">
          <div class="flex justify-between"><span class="text-slate-500">订单号</span><span class="font-medium text-primary">{{ order.orderNo }}</span></div>
          <div class="flex justify-between"><span class="text-slate-500">下单时间</span><span class="font-medium">{{ orderTime(order.createdAt) }}</span></div>
          <div v-if="order.payTime" class="flex justify-between"><span class="text-slate-500">支付时间</span><span class="font-medium">{{ order.payTime }}</span></div>
          <div class="flex justify-between"><span class="text-slate-500">备注</span><span class="font-medium" :class="order.userRemark ? '' : 'text-slate-400'">{{ order.userRemark || '无' }}</span></div>
        </div>
      </div>
    </div>

    <!-- Items -->
    <div class="bg-white border border-slate-200 rounded-xl overflow-hidden mb-gutter">
      <div class="px-6 py-4 border-b border-slate-100">
        <h3 class="font-h3 text-h3 text-slate-900">商品清单</h3>
      </div>
      <div class="overflow-x-auto">
        <table class="w-full text-left border-collapse">
          <thead class="bg-slate-50 border-b border-slate-200">
            <tr>
              <th class="px-6 py-3 font-table-header text-table-header text-slate-500 uppercase">商品</th>
              <th class="px-6 py-3 font-table-header text-table-header text-slate-500 uppercase">规格</th>
              <th class="px-6 py-3 font-table-header text-table-header text-slate-500 uppercase text-right">单价</th>
              <th class="px-6 py-3 font-table-header text-table-header text-slate-500 uppercase text-right">数量</th>
              <th class="px-6 py-3 font-table-header text-table-header text-slate-500 uppercase text-right">小计</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-slate-100">
            <tr v-for="item in order.items" :key="item.id" class="hover:bg-slate-50 h-[48px]">
              <td class="px-6 py-3 flex items-center gap-3">
                <img v-if="item.image" :src="resolveImageUrl(item.image)" class="w-10 h-10 rounded-lg object-cover shrink-0" alt="" />
                <div v-else class="w-10 h-10 rounded-lg bg-slate-100 flex items-center justify-center shrink-0">
                  <span class="material-symbols-outlined text-slate-400 text-sm">nutrition</span>
                </div>
                <span class="font-label-bold text-slate-800">{{ item.productName }}</span>
              </td>
              <td class="px-6 py-3 text-sm text-slate-600">{{ item.specName }}</td>
              <td class="px-6 py-3 text-sm text-right text-slate-600">¥{{ item.price }}</td>
              <td class="px-6 py-3 text-sm text-right text-slate-600">x{{ item.quantity }}</td>
              <td class="px-6 py-3 text-sm text-right font-medium text-slate-800">¥{{ item.subtotal }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="px-6 py-4 bg-slate-50 border-t border-slate-100">
        <div class="flex justify-end">
          <div class="w-72 space-y-2 text-sm">
            <div class="flex justify-between"><span class="text-slate-500">商品小计</span><span>¥{{ order.goodsAmount }}</span></div>
            <div class="flex justify-between"><span class="text-slate-500">配送费</span><span>¥{{ order.deliveryFee }}</span></div>
            <div v-if="Number(order.couponAmount) > 0" class="flex justify-between"><span class="text-slate-500">优惠券</span><span class="text-error">-¥{{ order.couponAmount }}</span></div>
            <div v-if="Number(order.discountAmount) > 0" class="flex justify-between"><span class="text-slate-500">满减</span><span class="text-error">-¥{{ order.discountAmount }}</span></div>
            <div class="flex justify-between pt-2 border-t border-slate-200 font-bold text-base">
              <span>{{ order.payStatus === 0 ? '订单金额' : '实付金额' }}</span><span class="text-primary">¥{{ order.payAmount }}</span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- Bottom Action Bar -->
    <div class="fixed bottom-0 right-0 left-60 h-20 bg-white border-t border-slate-200 px-gutter flex items-center justify-end gap-gutter z-50">
      <button class="px-6 py-2.5 rounded-lg border border-slate-200 text-slate-600 font-label-bold hover:bg-slate-50" @click="$router.push('/orders')">返回列表</button>
      <Popconfirm v-if="order.payStatus===0 && order.payMethod==='OFFLINE' && [3,4].includes(order.status) && ['owner','admin','finance'].includes(admin.staffRole)"
        title="确认线下收款" type="info" :message="'已实际收到 ¥' + Number(order.payAmount).toFixed(2) + '？确认后将登记收款。'" confirm-text="已收到款项" placement="top" @confirm="collect">
        <button class="px-6 py-2.5 rounded-lg bg-primary text-white">确认线下收款</button>
      </Popconfirm>
      <span v-if="order.status===7 && order.refundStatus===1">退款已批准，等待{{order.payMethod==='OFFLINE'?'财务登记退款':'渠道确认'}}</span>
      <template v-if="order.status === 7 && order.refundStatus===0 && order.refundNo && ['owner', 'admin', 'finance'].includes(admin.staffRole)">
        <PopInput title="拒绝退款" message="请填写拒绝原因" placeholder="拒绝原因" type="danger" confirm-text="确认拒绝" placement="top" @confirm="reviewRefund(false, $event)">
          <button :disabled="reviewing" class="px-6 py-2.5 rounded-lg border border-error text-error">拒绝退款</button>
        </PopInput>
        <Popconfirm title="同意退款" :message="'确认退款 ¥' + (order.refundAmount ?? order.payAmount) + '？'" type="info" confirm-text="确认退款" placement="top" @confirm="reviewRefund(true)">
          <button :disabled="reviewing" class="px-6 py-2.5 rounded-lg bg-primary text-white">同意退款</button>
        </Popconfirm>
      </template>
      <button v-if="order.status === 1 && (!order.groupBuyInstanceId || order.groupBuyInstance?.status===2)" class="px-6 py-2.5 rounded-lg border border-primary text-primary font-label-bold hover:bg-primary/5" @click="onAccept">接单</button>
      <PopInput v-if="order.status === 1 && (!order.groupBuyInstanceId || order.groupBuyInstance?.status===2)" title="拒单原因" :message="`拒单 ${order.orderNo} 后将释放库存，已付款订单需退款。请填写拒单原因。`" placeholder="请输入拒单原因" type="danger" confirm-text="确认拒单" placement="top" @confirm="onReject($event)">
        <button class="px-6 py-2.5 rounded-lg border border-error text-error font-label-bold hover:bg-error/5">拒单</button>
      </PopInput>
      <button v-if="order.status === 2" class="px-10 py-2.5 rounded-lg bg-primary text-white font-label-bold shadow-md hover:bg-primary-container" @click="onShip">标记发货</button>
      <PopInput v-if="order.deliveryType === 2 && order.status === 4 && order.payStatus === 1" title="核销自提码" message="请输入用户出示的自提码进行核销。" placeholder="输入自提码" type="info" confirm-text="核销" placement="top" @confirm="onPickupVerify($event)">
        <button class="px-10 py-2.5 rounded-lg bg-primary text-white font-label-bold shadow-md">核销自提码</button>
      </PopInput>
      <Popconfirm v-if="order.status === 3 && order.payStatus === 1" title="确认送达" :message="`确认订单 ${order.orderNo} 已送达？`" type="info" confirm-text="确认" placement="top" @confirm="onComplete">
        <button class="px-10 py-2.5 rounded-lg bg-primary text-white font-label-bold shadow-md hover:bg-primary-container">确认送达</button>
      </Popconfirm>
    </div>
  </div>
  <div v-else class="text-center text-slate-400 py-20">{{ loadError ? '加载失败' : '加载中...' }}</div>
</template>

<script setup lang="ts">
import { statusBadge, orderTime } from '@/utils/orderStatus';
import { ref, computed, onMounted } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useAdminStore } from '@/stores/admin';
import { adminOrderApi } from '@/api/modules/order';
import type { AdminOrderVO } from '@/api/types/order';
import { resolveImageUrl } from '@/utils/image';
import PopInput from '@/components/PopInput.vue';
import Popconfirm from '@/components/Popconfirm.vue';

const admin = useAdminStore();
const route = useRoute();
const router = useRouter();
import {request} from '@/api/request'
import {watch} from 'vue'
import {toast} from '@/utils/toast'
const order = ref<AdminOrderVO | null>(null);
const dispatch=ref({courier:'',phone:'',eta:''});
const proofFile=ref<File>(),sending=ref(false);
watch(order,o=>{if(o)dispatch.value={courier:o.courierName||'',phone:o.courierPhone||'',eta:o.delivery?.eta||''}});
async function saveDispatch(){
 if(!order.value||sending.value)return;
 sending.value=true;
 try{
  let proof=order.value.delivery?.proof;
  if(proofFile.value){
    const form=new FormData();
    form.append('file',proofFile.value);
    proof=await request<string>({url:'/api/admin/file/upload',method:'POST',data:form,headers:{'Content-Type':'multipart/form-data'}});
  }
  await request({url:'/api/admin/order/'+order.value.orderNo+'/delivery',method:'POST',data:{...dispatch.value,proof}});
  proofFile.value=undefined;
  await load();
  toast.success('配送信息已更新');
 }finally{sending.value=false}
}
const loadError = ref(false);



const progressSteps = computed(() => {
  if (!order.value) return [];
  const o = order.value;
  const s = o.status;
  const pickup = o.deliveryType === 2;
  const offline = o.payMethod === 'OFFLINE';
  const payment = {
    label: offline ? (o.payStatus ? '线下已收款' : '线下待收款') : (o.payMethod === 'ZERO' ? '无需付款' : '支付'),
    time: o.payTime || '',
    completed: o.payStatus === 1,
    current: offline ? !o.payStatus && (s === 3 || s === 4) : s === 0
  };
  return [
    { label: '下单成功', time: o.createdAt, completed: true, current: false },
    ...offline ? [] : [payment],
    { label: '商家接单', time: '', completed: s >= 2, current: s === 1 },
    { label: '备货中', time: '', completed: s >= 3, current: s === 2 },
    { label: pickup ? '待自提' : '配送中', time: o.deliveredAt || '', completed: s === 5 || offline && (s === 3 || s === 4), current: !offline && (s === 3 || s === 4) },
    ...offline ? [payment] : [],
    { label: pickup ? '已核销' : '已送达', time: o.finishedAt || '', completed: s === 5, current: false },
  ];
});

async function replyRequest(text:string) {
  if (!order.value) return;
  await adminOrderApi.fulfillment(order.value.orderNo, text);
  await load();
}

async function collect() {
  if (!order.value) return;
  await request({ url: '/api/admin/payment/' + order.value.orderNo + '/collect', method: 'POST' });
  await load();
  toast.success('线下收款已登记');
}

async function load() {
  const orderNo = String(route.params.id || '');
  if (!orderNo) return;
  try {
    order.value = await adminOrderApi.detail(orderNo);
  } catch (e) {
    loadError.value = true;
    console.warn('加载订单详情失败', e);
  }
}

const reviewing = ref(false);
async function reviewRefund(approve: boolean, reason = '') {
  const no = order.value?.refundNo;
  if (!no || reviewing.value || (!approve && !reason.trim())) return;
  reviewing.value = true;
  try {
    if (approve) await adminOrderApi.approveRefund(no);
    else await adminOrderApi.rejectRefund(no, reason.trim());
    await load();
  } finally {
    reviewing.value = false;
  }
}

async function onAccept() {
  if (!order.value) return;
  await adminOrderApi.accept(order.value.orderNo);
  await load();
}
async function onReject(reason: string) {
  if (!order.value) return;
  await adminOrderApi.reject(order.value.orderNo, reason);
  router.push('/orders');
}
async function onShip() {
  if (!order.value) return;
  await adminOrderApi.ship(order.value.orderNo, { deliveryType: order.value.deliveryType });
  await load();
}
async function onPickupVerify(code: string) {
  if (!order.value) return;
  await adminOrderApi.pickupVerify(order.value.orderNo, code);
  await load();
}
async function onComplete() {
  if (!order.value) return;
  await adminOrderApi.complete(order.value.orderNo);
  await load();
}

onMounted(load);
</script>
