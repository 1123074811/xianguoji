<template>
  <div>
    <!-- Page Header -->
    <div class="mb-stack-lg flex justify-between items-end">
      <div>
        <h2 class="font-h2 text-h2 text-on-surface mb-1">订单管理</h2>
        <p class="font-body-sm text-body-sm text-on-surface-variant">高效管理和处理您的生鲜水果订单。</p>
      </div>
      <button @click="refreshAll" class="bg-primary hover:bg-primary-container text-white px-stack-md py-2 rounded-lg font-label-bold flex items-center gap-2 transition-transform active:scale-95 shadow-sm">
        <span class="material-symbols-outlined text-[18px]">refresh</span>
        刷新
      </button>
    </div>

    <div v-if="requests.length || tickets.length" class="p-4 mb-4 bg-white rounded-xl">
      <h3 class="font-bold">待处理服务</h3>
      <button v-for="item in requests" :key="item.orderNo" class="block text-primary mt-3 text-sm break-all text-left" @click="$router.push('/orders/'+item.orderNo)">
        {{ item.orderNo }}　{{ item.note }} ›
      </button>
      <div v-for="ticket in tickets" :key="ticket.id" class="flex items-center justify-between gap-3 mt-3 text-sm">
        <div class="break-all">工单 #{{ticket.id}}　{{ticket.content}}
          <img v-for="img in ticketImages(ticket.images)" :key="img" :src="img" class="h-24 mt-2" alt="反馈附件" />
        </div>
        <PopInput title="处理服务工单" message="请填写具体处理结果，回复后工单将标为已处理。" placeholder="回复内容" confirm-text="发送回复" @confirm="replyTicket(ticket.id,$event)">
          <button class="text-primary whitespace-nowrap">回复工单</button>
        </PopInput>
      </div>
    </div>
    <div v-if="replacements.length" class="p-5 mb-4 rounded-xl bg-white">
      <h3 class="font-bold mb-3">补换货处理</h3>
      <div class="flex items-center gap-4 py-3 text-sm border-t" v-for="item in replacements" :key="item.id">
        <button class="text-primary" @click="$router.push('/orders/'+item.orderNo)">{{item.orderNo}}</button>
        <span class="flex-1 break-all">{{item.kind==='replace'?'换货':'补发'}} · {{item.name}} {{item.spec}} × {{item.quantity}}　{{item.reason}}</span>
        <template v-if="item.state==='pending'">
          <PopInput title="确认发出" message="发出后扣减对应库存，换回商品需另行验收。" placeholder="配送或换货安排" confirm-text="确认发出" @confirm="process(item.id,'sent',$event)">
            <button class="text-primary">确认发出</button>
          </PopInput>
          <PopInput title="拒绝申请" message="请向买家说明原因" placeholder="拒绝原因" confirm-text="确认" @confirm="process(item.id,'rejected',$event)">
            <button class="text-red-700">拒绝</button>
          </PopInput>
        </template>
        <span v-else>待买家收货</span>
      </div>
    </div>
    <div v-if="canInvoice" class="p-4 mb-4 bg-white rounded-xl">
      <button @click="loadInvoices" class="text-primary">查看待处理发票申请 ›</button>
      <div v-if="invoices && !invoices.length" class="mt-3 text-sm">暂无待处理申请</div>
      <div v-for="bill in invoices" :key="bill.orderNo" class="flex items-center justify-between gap-3 mt-3 text-sm">
        <span>{{ bill.orderNo }}　{{bill.title}}　¥{{bill.amount}}</span>
        <select v-model="bill.decision" class="p-2 border rounded-lg">
          <option value="processing">处理中</option><option value="more">请补资料</option>
          <option value="issued">已开具</option><option value="rejected">驳回</option>
        </select>
        <input v-if="bill.decision==='issued'" v-model="bill.document" class="p-2 border rounded-lg" placeholder="HTTPS 票据下载地址">
        <input v-model="bill.note" maxlength="180" class="p-2 border rounded-lg" placeholder="处理说明">
        <button class="text-primary" @click="replyBill(bill)">回复申请</button>
      </div>
    </div>
    <!-- Tabs Section -->
    <div class="bg-white border border-outline-variant rounded-xl overflow-hidden mb-stack-md">
      <div class="flex border-b border-outline-variant overflow-x-auto">
        <button v-for="tab in tabs" :key="tab.value" @click="changeTab(tab.value)"
          class="px-6 py-4 font-label-bold whitespace-nowrap transition-colors"
          :class="activeStatus === tab.value ? 'text-primary border-b-2 border-primary' : 'text-on-surface-variant hover:text-primary border-b-2 border-transparent'">
          {{ tab.label }}
        </button>
      </div>

      <!-- Filter Bar -->
      <div class="p-stack-md grid grid-cols-1 md:grid-cols-4 lg:grid-cols-12 gap-stack-md items-end bg-surface-container-lowest">
        <div class="lg:col-span-3">
          <label class="block font-label-bold text-on-surface-variant mb-1">订单号 / 手机号</label>
          <div class="relative">
            <span class="material-symbols-outlined absolute left-3 top-1/2 -translate-y-1/2 text-on-surface-variant text-[20px]">search</span>
            <input v-model="filters.keyword" @keydown.enter="applyFilter" class="w-full pl-10 pr-4 py-2 bg-white border border-outline-variant rounded-lg focus:ring-2 focus:ring-primary focus:border-primary outline-none transition-all font-body-md" placeholder="搜索订单..." type="text" />
          </div>
        </div>
        <div class="lg:col-span-4">
          <label class="block font-label-bold text-on-surface-variant mb-1">日期范围</label>
          <div class="flex items-center gap-2">
            <input v-model="filters.startDate" class="flex-1 px-3 py-2 bg-white border border-outline-variant rounded-lg focus:ring-1 focus:ring-primary outline-none font-body-sm" type="date" />
            <span class="text-on-surface-variant">至</span>
            <input v-model="filters.endDate" class="flex-1 px-3 py-2 bg-white border border-outline-variant rounded-lg focus:ring-1 focus:ring-primary outline-none font-body-sm" type="date" />
          </div>
        </div>
        <div class="lg:col-span-3 col-start-1 lg:col-start-auto flex gap-2">
          <button @click="resetFilter" class="flex-1 py-2 bg-surface-container-high hover:bg-surface-variant text-on-surface font-label-bold rounded-lg transition-colors">重置</button>
          <button @click="applyFilter" class="flex-1 py-2 bg-primary text-white font-label-bold rounded-lg transition-colors">应用筛选</button>
        </div>
      </div>
    </div>

    <!-- Data Table -->
    <div class="bg-white border border-outline-variant rounded-xl overflow-hidden shadow-sm">
      <div v-if="loading" class="text-center text-sm text-slate-400 py-12">加载中...</div>
      <div v-else-if="!orders.length" class="text-center text-sm text-slate-400 py-12">暂无订单</div>
      <div v-else class="overflow-x-auto">
        <table class="w-full border-collapse">
          <thead>
            <tr class="bg-surface-container-low border-b border-outline-variant h-12">
              <th class="px-stack-md text-left font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">订单号</th>
              <th class="px-stack-md text-left font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">下单时间</th>
              <th class="px-stack-md text-left font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">客户</th>
              <th class="px-stack-md text-left font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">商品摘要</th>
              <th class="px-stack-md text-right font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">金额</th>
              <th class="px-stack-md text-center font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">配送方式</th>
              <th class="px-stack-md text-center font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">订单类型</th>
              <th class="px-stack-md text-center font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">状态</th>
              <th class="px-stack-md text-right font-table-header text-table-header text-on-surface-variant uppercase tracking-wider">操作</th>
            </tr>
          </thead>
          <tbody class="divide-y divide-outline-variant">
            <tr v-for="order in orders" :key="order.orderNo" class="hover:bg-[#F1F8E9] transition-colors group">
              <td class="px-stack-md py-3 font-label-bold text-primary cursor-pointer hover:underline" @click="$router.push(`/orders/${order.orderNo}`)">{{ order.orderNo }}</td>
              <td class="px-stack-md py-3 font-body-sm text-on-surface-variant">{{ order.createdAt }}</td>
              <td class="px-stack-md py-3">
                <div class="font-label-bold text-on-surface">{{ order.consignee }}</div>
                <div class="text-[10px] text-on-surface-variant">{{ order.consigneePhone }}</div>
              </td>
              <td class="px-stack-md py-3">
                <div class="flex flex-col">
                  <span class="font-body-md text-on-surface truncate max-w-[200px]">{{ summarizeItems(order.items) }}</span>
                  <span class="text-[11px] text-on-surface-variant">共 {{ order.items.length }} 项 / {{ totalQuantity(order.items) }} 件</span>
                </div>
              </td>
              <td class="px-stack-md py-3 text-right font-label-bold">¥{{ order.payAmount }}</td>
              <td class="px-stack-md py-3 text-center">
                <span class="inline-flex items-center gap-1 px-2 py-0.5 rounded text-[11px] font-bold bg-slate-100 text-slate-700">
                  <span class="material-symbols-outlined text-[14px]">{{ order.deliveryType === 1 ? 'local_shipping' : 'storefront' }}</span>
                  {{ order.deliveryType === 1 ? '配送' : '自提' }}
                </span>
              </td>
              <td class="px-stack-md py-3 text-center">
                <span v-if="order.groupBuyInstanceId" class="inline-flex items-center gap-1 px-2 py-0.5 rounded text-[11px] font-bold bg-green-50 text-green-700 border border-green-200">
                  <span class="material-symbols-outlined text-[14px]">groups</span>
                  拼团
                </span>
                <span v-else class="inline-flex items-center gap-1 px-2 py-0.5 rounded text-[11px] font-bold bg-slate-50 text-slate-500 border border-slate-200">
                  <span class="material-symbols-outlined text-[14px]">person</span>
                  单独购买
                </span>
              </td>
              <td class="px-stack-md py-3 text-center">
                <span class="inline-flex items-center px-2.5 py-0.5 rounded-full text-xs font-medium border" :class="statusBadge(order.status).cls">{{ statusBadge(order.status).label }}</span>
              </td>
              <td class="px-stack-md py-3 text-right">
                <div class="flex items-center justify-end gap-2">
                  <Popconfirm
                    v-if="order.status === 1 && (!order.groupBuyInstanceId || order.groupBuyInstance?.status===2)"
                    title="确认接单"
                    :message="`确认接单 ${order.orderNo}？接单后需尽快备货发货。`"
                    type="info"
                    confirm-text="接单"
                    placement="left"
                    @confirm="acceptOrder(order)"
                  >
                    <button
                      title="接单（确认有库存可发货）"
                      class="w-8 h-8 flex items-center justify-center rounded-full bg-primary text-white hover:bg-primary-container transition-colors shadow-sm"
                    >
                      <span class="material-symbols-outlined text-[18px]">check</span>
                    </button>
                  </Popconfirm>
                  <PopInput
                    v-if="order.status === 1 && (!order.groupBuyInstanceId || order.groupBuyInstance?.status===2)"
                    title="拒单原因"
                    :message="`拒单 ${order.orderNo} 后金额将原路退回，请填写拒单原因。`"
                    placeholder="请输入拒单原因"
                    type="danger"
                    confirm-text="确认拒单"
                    placement="left"
                    @confirm="rejectOrder(order, $event)"
                  >
                    <button
                      title="拒单（订单将关闭，金额原路退回）"
                      class="w-8 h-8 flex items-center justify-center rounded-full bg-red-500 text-white hover:bg-red-600 transition-colors shadow-sm"
                    >
                      <span class="material-symbols-outlined text-[18px]">close</span>
                    </button>
                  </PopInput>
                  <button
                    v-if="order.status === 2"
                    @click="shipOrder(order)"
                    class="px-3 py-1.5 bg-primary text-white text-xs font-bold rounded-lg hover:bg-primary-container transition-colors shadow-sm"
                  >
                    标记发货
                  </button>
                  <Popconfirm v-if="order.status === 3" title="确认送达" :message="`确认订单 ${order.orderNo} 已送达？`" type="info" confirm-text="确认" placement="left" @confirm="completeOrder(order)">
                    <button class="px-3 py-1.5 bg-primary text-white text-xs font-bold rounded-lg hover:bg-primary-container">确认送达</button>
                  </Popconfirm>
                  <button
                    title="查看订单详情"
                    @click="$router.push(`/orders/${order.orderNo}`)"
                    class="w-8 h-8 flex items-center justify-center rounded-full bg-slate-100 text-slate-500 hover:bg-slate-200 transition-colors"
                  >
                    <span class="material-symbols-outlined text-[18px]">visibility</span>
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <!-- Pagination Footer -->
      <div class="px-stack-md py-4 bg-surface-container-lowest border-t border-outline-variant flex items-center justify-between">
        <span class="text-body-sm text-on-surface-variant">显示第 {{ pageStart }}-{{ pageEnd }} 条，共 {{ total }} 条订单</span>
        <div class="flex items-center gap-2">
          <button :disabled="page <= 1" @click="page--; loadOrders()" class="p-2 border border-outline-variant rounded-lg hover:bg-surface-variant disabled:opacity-30">
            <span class="material-symbols-outlined text-[18px]">chevron_left</span>
          </button>
          <span class="px-3 text-sm">第 {{ page }} / {{ totalPages }} 页</span>
          <button :disabled="page >= totalPages" @click="page++; loadOrders()" class="p-2 border border-outline-variant rounded-lg hover:bg-surface-variant disabled:opacity-30">
            <span class="material-symbols-outlined text-[18px]">chevron_right</span>
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue';
import { adminOrderApi } from '@/api/modules/order';
import type { AdminOrderVO, AdminOrderItemVO } from '@/api/types/order';
import Popconfirm from '@/components/Popconfirm.vue';
import PopInput from '@/components/PopInput.vue';

const tabs: { label: string; value?: number }[] = [
  { label: '全部' },
  { label: '待付款', value: 0 },
  { label: '待接单', value: 1 },
  { label: '备货中', value: 2 },
  { label: '配送中', value: 3 },
  { label: '待自提', value: 4 },
  { label: '已完成', value: 5 },
  { label: '已取消', value: 6 },
  { label: '退款中', value: 7 },
  { label: '已退款', value: 8 },
];

const STATUS_MAP: Record<number, { label: string; cls: string }> = {
  0: { label: '待付款', cls: 'bg-slate-100 text-slate-500 border-slate-200' },
  1: { label: '待接单', cls: 'bg-orange-50 text-orange-700 border-orange-200' },
  2: { label: '备货中', cls: 'bg-blue-50 text-blue-700 border-blue-200' },
  3: { label: '配送中', cls: 'bg-green-50 text-green-700 border-green-200' },
  4: { label: '待自提', cls: 'bg-green-50 text-green-700 border-green-200' },
  5: { label: '已完成', cls: 'bg-slate-100 text-slate-500 border-slate-200' },
  7: { label: '退款中', cls: 'bg-purple-50 text-purple-700 border-purple-200' },
  8: { label: '已退款', cls: 'bg-purple-100 text-purple-700 border-purple-300' },
  6: { label: '已取消', cls: 'bg-slate-100 text-slate-600 border-slate-200' },
};

const activeStatus = ref<number | undefined>(undefined);
const filters = ref({ keyword: '', startDate: '', endDate: '' });
const orders = ref<AdminOrderVO[]>([]);
const loading = ref(false);
const total = ref(0);
const page = ref(1);
const size = ref(20);

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / size.value)));
const pageStart = computed(() => (orders.value.length ? (page.value - 1) * size.value + 1 : 0));
const pageEnd = computed(() => (page.value - 1) * size.value + orders.value.length);

function statusBadge(s: number) {
  return STATUS_MAP[s] || { label: `状态${s}`, cls: 'bg-slate-100 text-slate-600 border-slate-200' };
}
function summarizeItems(items: AdminOrderItemVO[]) {
  if (!items?.length) return '-';
  const head = items.slice(0, 2).map((i) => i.productName).join(', ');
  return items.length > 2 ? `${head}...` : head;
}
function totalQuantity(items: AdminOrderItemVO[]) {
  return items?.reduce((s, i) => s + i.quantity, 0) || 0;
}

async function loadOrders() {
  loading.value = true;
  try {
    const data = await adminOrderApi.page({
      page: page.value,
      size: size.value,
      status: activeStatus.value,
      keyword: filters.value.keyword || undefined,
      startDate: filters.value.startDate || undefined,
      endDate: filters.value.endDate || undefined,
    });
    orders.value = data.list;
    total.value = data.total;
  } catch (e) {
    console.warn('加载订单失败', e);
  } finally {
    loading.value = false;
  }
}

function changeTab(value?: number) {
  activeStatus.value = value;
  page.value = 1;
  loadOrders();
}
function applyFilter() {
  page.value = 1;
  loadOrders();
}
function resetFilter() {
  filters.value = { keyword: '', startDate: '', endDate: '' };
  page.value = 1;
  loadOrders();
}

async function acceptOrder(order: AdminOrderVO) {
  await adminOrderApi.accept(order.orderNo);
  await loadOrders();
}
async function rejectOrder(order: AdminOrderVO, reason: string) {
  await adminOrderApi.reject(order.orderNo, reason);
  await loadOrders();
}
async function shipOrder(order: AdminOrderVO) {
  await adminOrderApi.ship(order.orderNo, { deliveryType: order.deliveryType });
  await loadOrders();
}
async function completeOrder(order: AdminOrderVO) {
  await adminOrderApi.complete(order.orderNo);
  await loadOrders();
}

import {useAdminStore} from '@/stores/admin';
const canInvoice=computed(()=>['owner','admin','finance'].includes(useAdminStore().staffRole));
import {request} from '@/api/request';
interface Bill {orderNo:string;title:string;amount:number;decision:string;note:string;document:string}
const invoices=ref<Bill[]>();
async function loadInvoices(){
  invoices.value=(await adminOrderApi.invoices()).map(x=>({...x,decision:'processing',note:'',document:''}))
}
async function replyBill(bill:Bill){
  await request({url:'/api/admin/invoice/'+bill.orderNo,method:'POST',data:{text:bill.note,state:bill.decision,document:bill.document}});
  await loadInvoices()
}
interface Replacement {id:number;orderNo:string;state:string;kind:string;quantity:number;reason:string;name:string;spec:string}
const replacements=ref<Replacement[]>([]);
async function process(id:number,state:string,text:string){
 await request({url:'/api/admin/replacements/'+id,method:'POST',data:{state,text}});
 await loadRequests();
}
const requests=ref<Awaited<ReturnType<typeof adminOrderApi.requests>>>([]);
const tickets=ref<Awaited<ReturnType<typeof adminOrderApi.tickets>>>([]);
function ticketImages(value?:string) {
  try {
    const images=typeof value==='string'?JSON.parse(value):value;
    return Array.isArray(images)?images.filter(x=>typeof x==='string'&&/^\/(?!\/)/.test(x)):[];
  } catch { return [] }
}
async function loadRequests() {
  [requests.value,tickets.value,replacements.value]=await Promise.all([adminOrderApi.requests(),adminOrderApi.tickets(),request<Replacement[]>({url:'/api/admin/replacements'})]);
}
async function replyTicket(id:number,text:string){
  await adminOrderApi.replyTicket(id,text);
  await loadRequests();
}
function refreshAll(){return Promise.all([loadOrders(),loadRequests()])}
onMounted(refreshAll);
</script>
