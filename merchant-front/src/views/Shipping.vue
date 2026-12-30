<template>
  <div>
    <!-- Page Header -->
    <div class="mb-8 flex justify-between items-end">
      <div>
        <h1 class="font-h1 text-h1 text-on-surface mb-2">配送管理</h1>
        <p class="font-body-md text-body-md text-slate-500">协调您的物流网络并优化区域覆盖范围。</p>
      </div>
      <div class="flex bg-surface-container-low p-1 rounded-xl">
        <button @click="activeTab = 'pickup'" class="px-6 py-2 rounded-lg font-label-bold text-label-bold flex items-center gap-2 transition-colors"
          :class="activeTab === 'pickup' ? 'bg-white shadow-sm text-primary' : 'text-slate-500 hover:text-primary'">
          <span class="material-symbols-outlined text-lg">store</span>
          自提点
        </button>
        <button @click="activeTab = 'delivery'" class="px-6 py-2 rounded-lg font-label-bold text-label-bold flex items-center gap-2 transition-colors"
          :class="activeTab === 'delivery' ? 'bg-white shadow-sm text-primary' : 'text-slate-500 hover:text-primary'">
          <span class="material-symbols-outlined text-lg">settings_ethernet</span>
          配送设置
        </button>
      </div>
    </div>

    <!-- Dashboard Grid -->
    <div v-show="activeTab === 'pickup'" class="grid grid-cols-12 gap-6">
      <!-- Pickup Points Overview -->
      <div class="col-span-12 space-y-6">
        <div class="grid grid-cols-2 gap-6">
          <div v-for="(point, idx) in pickupPoints" :key="point.id" class="bg-white border border-outline-variant p-6 rounded-xl hover:shadow-md transition-shadow group relative overflow-hidden">
            <div class="absolute top-0 right-0 p-4">
              <span class="text-xs font-bold px-2.5 py-1 rounded-full" :class="point.status === 1 ? 'bg-green-100 text-green-700' : 'bg-slate-100 text-slate-600'">{{ point.status === 1 ? '运营中' : '已停用' }}</span>
            </div>
            <div class="mb-4">
              <div class="w-12 h-12 rounded-lg flex items-center justify-center mb-4 group-hover:scale-110 transition-transform" :class="getPointIconBg(idx)">
                <span class="material-symbols-outlined" :class="getPointIconColor(idx)" style="font-variation-settings: 'FILL' 1;">{{ getPointIcon(idx) }}</span>
              </div>
              <h3 class="font-h3 text-h3 mb-1">{{ point.name }}</h3>
              <p class="text-slate-500 font-body-sm text-body-sm">{{ point.address }}</p>
              <p v-if="point.phone" class="text-slate-400 font-body-sm text-body-sm mt-1">{{ point.phone }}</p>
            </div>
            <div class="flex justify-between items-center pt-4 border-t border-slate-100">
              <div>
                <p class="text-[10px] text-slate-400 uppercase font-bold">营业时间</p>
                <p class="font-label-bold text-primary text-sm">{{ point.businessHours || '—' }}</p>
              </div>
              <div class="flex gap-1">
                <Tooltip text="编辑自提点">
                  <button class="p-2 hover:bg-primary/10 rounded-lg transition-colors" @click="openEditModal(point)">
                    <span class="material-symbols-outlined text-slate-400 hover:text-primary">edit</span>
                  </button>
                </Tooltip>
                <Popconfirm title="删除自提点" message="确定删除该自提点？此操作不可撤销。" type="danger" confirm-text="删除" @confirm="doDeletePickupPoint(point.id)">
                  <Tooltip text="删除自提点">
                    <button class="p-2 hover:bg-error/10 rounded-lg transition-colors">
                      <span class="material-symbols-outlined text-slate-400 hover:text-error">delete</span>
                    </button>
                  </Tooltip>
                </Popconfirm>
              </div>
            </div>
          </div>

          <!-- Add New Hub -->
          <button @click="openCreateModal" class="bg-slate-50 border-2 border-dashed border-slate-200 p-6 rounded-xl hover:bg-slate-100 hover:border-primary/50 transition-all flex flex-col items-center justify-center text-slate-400 group">
            <div class="w-12 h-12 rounded-full border-2 border-dashed border-slate-300 flex items-center justify-center mb-3 group-hover:text-primary group-hover:border-primary transition-colors">
              <span class="material-symbols-outlined">add</span>
            </div>
            <span class="font-label-bold text-label-bold group-hover:text-primary">添加新自提点</span>
          </button>
        </div>

        <section class="bg-white border border-outline-variant rounded-xl overflow-hidden shadow-sm">
          <div class="p-6 flex items-center justify-between gap-4">
            <div>
              <h2 class="font-h2 text-h2 text-on-surface">配送服务范围</h2>
              <p class="text-sm text-slate-500 mt-1">按收货地址到配送中心的直线距离判断是否可送。</p>
            </div>
            <button @click="saveServiceArea" :disabled="!areaValid || saving" class="px-5 py-2 bg-primary text-sm text-white font-label-bold rounded-lg disabled:opacity-50">
              {{ saving ? '保存中…' : '保存范围' }}
            </button>
          </div>
          <div class="px-6 grid grid-cols-3 gap-4 text-sm text-slate-700">
            <label>中心经度
              <input v-model.number="lng" type="number" min="-180" max="180" step="0.000001" class="mt-2 w-full px-3 py-2 border rounded-lg" placeholder="−180 至 180" />
            </label>
            <label>中心纬度
              <input v-model.number="lat" type="number" min="-90" max="90" step="0.000001" class="mt-2 w-full px-3 py-2 border rounded-lg" placeholder="−90 至 90" />
            </label>
            <label>配送半径（公里）
              <input v-model.number="serviceRadiusKm" type="number" min="0.001" max="50" step="0.001" class="mt-2 w-full px-3 py-2 border rounded-lg" placeholder="最多 50 公里" />
            </label>
          </div>
          <div class="px-6 py-4 flex flex-wrap items-center gap-2 text-sm">
            <span v-if="!settingsLoaded" class="text-slate-500">请先加载配送设置</span>
            <span v-else-if="!areaValid" class="text-amber-800">请填写有效坐标和 0.001 至 50 公里的半径。</span>
            <span v-else class="text-slate-500">范围内的地址还需满足起送价。</span>
            <button v-for="point in centers" :key="point.id" class="px-3 py-1 bg-emerald-50 text-primary rounded-full" @click="useCenter(point)">以{{ point.name }}为中心</button>
          </div>
          <div v-if="showMap" ref="rangeMapRef" class="h-80 w-full"></div>
        </section>
      </div>

    </div>

    <!-- Delivery Settings Tab -->
    <div v-show="activeTab === 'delivery'" class="grid grid-cols-12 gap-6">
      <!-- Settings Sidebar -->
      <div class="col-span-12 md:col-span-8 space-y-6">
        <!-- Pricing Rules -->
        <div class="bg-white border border-outline-variant rounded-xl p-6 shadow-sm">
          <h3 class="font-h3 text-h3 mb-6 flex items-center gap-2">
            <span class="material-symbols-outlined text-primary">payments</span>
            定价规则
          </h3>
          <div class="space-y-4">
            <div>
              <label class="block font-label-bold text-label-bold text-slate-700 mb-2">起送价</label>
              <div class="relative">
                <span class="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400">¥</span>
                <input v-model="deliverySetting.minOrderAmount" class="w-full pl-8 pr-4 py-2.5 bg-slate-50 border border-slate-200 rounded-lg focus:ring-primary focus:border-primary outline-none" type="number" min="0" max="99999999.99" step="0.01" />
              </div>
            </div>
            <div>
              <label class="block font-label-bold text-label-bold text-slate-700 mb-2">基础配送费</label>
              <div class="relative">
                <span class="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400">¥</span>
                <input v-model="deliverySetting.baseFee" class="w-full pl-8 pr-4 py-2.5 bg-slate-50 border border-slate-200 rounded-lg focus:ring-primary focus:border-primary outline-none" type="number" min="0" max="99999999.99" step="0.01" />
              </div>
            </div>
            <div>
              <label class="block font-label-bold text-label-bold text-slate-700 mb-2">免运费阈值</label>
              <div class="relative">
                <span class="absolute left-3 top-1/2 -translate-y-1/2 text-slate-400">¥</span>
                <input v-model="deliverySetting.freeAmount" class="w-full pl-8 pr-4 py-2.5 bg-slate-50 border border-slate-200 rounded-lg focus:ring-primary focus:border-primary outline-none" type="number" min="0" max="99999999.99" step="0.01" />
              </div>
            </div>
            <button @click="saveDeliverySetting" :disabled="saving || !settingsLoaded" class="w-full py-3 bg-secondary-container text-on-secondary-container font-label-bold rounded-lg hover:bg-secondary-container/80 transition-colors disabled:opacity-50">
              {{ saving ? '保存中...' : '更新定价' }}
            </button>
          </div>
        </div>

        <!-- Time Slot Management -->
        <div class="bg-white border border-outline-variant rounded-xl p-6 shadow-sm">
          <h3 class="font-h3 text-h3 mb-6 flex items-center gap-2">
            <span class="material-symbols-outlined text-primary">schedule</span>
            配送时段
          </h3>
          <div class="space-y-4">
            <div v-if="deliverySetting.timeSlots && Array.isArray(deliverySetting.timeSlots)">
              <div v-for="(slot, si) in deliverySetting.timeSlots" :key="si" class="flex items-center justify-between p-3 bg-slate-50 rounded-lg border border-slate-200">
                <span class="font-body-md text-body-md">{{ slot.label || slot }}</span>
              </div>
            </div>
            <div v-else class="text-sm text-slate-400">暂无时段数据，请在配送设置中配置</div>
          </div>
        </div>

        <!-- Logistics Health Card -->
        <div class="bg-primary text-white rounded-xl p-6 shadow-lg shadow-primary/20 relative overflow-hidden">
          <div class="absolute -right-4 -bottom-4 opacity-10">
            <span class="material-symbols-outlined text-[120px]">local_shipping</span>
          </div>
          <div class="relative z-10">
            <h4 class="font-label-bold text-white/80 uppercase text-[10px] tracking-widest mb-1">近7天下单 · 已付配送单完成率</h4>
            <div class="text-3xl font-bold mb-4">{{ shipping?.orders ? (100 * shipping.completed / shipping.orders).toFixed(1) + '%' : '—' }}</div>
            <div class="flex items-center gap-2 text-xs bg-white/10 w-fit px-2 py-1 rounded">
              <span v-if="shipping">已完成 {{ shipping.completed }} / {{ shipping.orders }} 单</span>
              <span v-else>暂无数据</span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- Pickup Point List Table -->
    <div v-show="activeTab === 'pickup'" class="mt-12 bg-white border border-outline-variant rounded-xl overflow-hidden shadow-sm">
      <div class="p-6 border-b border-slate-100 flex items-center justify-between">
        <h3 class="font-h3 text-h3">自提点列表</h3>
        <span class="text-sm text-slate-400">共 {{ pickupPoints.length }} 个自提点</span>
      </div>
      <table class="w-full text-left">
        <thead>
          <tr class="bg-slate-50 border-b border-slate-100 h-10">
            <th class="px-6 font-table-header text-table-header text-slate-500 uppercase">名称</th>
            <th class="px-6 font-table-header text-table-header text-slate-500 uppercase">地址</th>
            <th class="px-6 font-table-header text-table-header text-slate-500 uppercase">电话</th>
            <th class="px-6 font-table-header text-table-header text-slate-500 uppercase">营业时间</th>
            <th class="px-6 font-table-header text-table-header text-slate-500 uppercase">排序</th>
            <th class="px-6 font-table-header text-table-header text-slate-500 uppercase"></th>
          </tr>
        </thead>
        <tbody class="divide-y divide-slate-100">
          <tr v-for="point in pickupPoints" :key="point.id" class="hover:bg-slate-50 transition-colors h-[48px]">
            <td class="px-6 font-body-md text-body-md font-semibold">{{ point.name }}</td>
            <td class="px-6 font-body-md text-body-md text-slate-600">{{ point.address }}</td>
            <td class="px-6 font-body-md text-body-md">{{ point.phone || '—' }}</td>
            <td class="px-6 font-body-md text-body-md">{{ point.businessHours || '—' }}</td>
            <td class="px-6 font-body-md text-body-md">{{ point.sort }}</td>
            <td class="px-6 text-right">
              <Popconfirm title="删除自提点" message="确定删除该自提点？此操作不可撤销。" type="danger" confirm-text="删除" @confirm="doDeletePickupPoint(point.id)">
                <button class="text-error hover:underline text-xs font-bold">删除</button>
              </Popconfirm>
            </td>
          </tr>
          <tr v-if="pickupPoints.length === 0">
            <td colspan="6" class="px-6 py-8 text-center text-slate-400">暂无自提点数据</td>
          </tr>
        </tbody>
      </table>
    </div>

    <!-- FAB -->
    <button @click="openCreateModal" class="fixed bottom-8 right-8 w-14 h-14 bg-primary text-white rounded-full shadow-2xl flex items-center justify-center hover:scale-110 active:scale-95 transition-all z-50">
      <span class="material-symbols-outlined text-3xl">add_location</span>
    </button>

    <!-- Pickup Point Modal -->
    <div v-if="modalOpen" class="fixed inset-0 z-[60] bg-black/40 flex items-center justify-center p-4" @click.self="closeModal">
      <div class="bg-white rounded-2xl shadow-2xl w-full max-w-3xl max-h-[90vh] overflow-hidden flex flex-col">
        <div class="px-6 py-4 border-b border-slate-100 flex items-center justify-between">
          <h3 class="font-h3 text-h3">{{ modalForm.id ? '编辑自提点' : '新增自提点' }}</h3>
          <button @click="closeModal" class="p-1 hover:bg-slate-100 rounded">
            <span class="material-symbols-outlined text-slate-500">close</span>
          </button>
        </div>
        <div class="flex-1 overflow-auto grid grid-cols-1" :class="{ 'md:grid-cols-2': showMap }">
          <!-- Left: form -->
          <div class="p-6 space-y-4 border-r border-slate-100">
            <div>
              <label class="block text-xs font-label-bold text-slate-700 mb-1">名称 *</label>
              <input v-model.trim="modalForm.name" maxlength="64" class="w-full px-3 py-2 border border-slate-200 rounded-lg focus:ring-1 focus:ring-primary outline-none" placeholder="如：文三路自提点" />
            </div>
            <div>
              <label class="block text-xs font-label-bold text-slate-700 mb-1">地址 *</label>
              <input v-model.trim="modalForm.address" maxlength="255" class="w-full px-3 py-2 border border-slate-200 rounded-lg focus:ring-1 focus:ring-primary outline-none" placeholder="请填写完整地址" />
            </div>
            <div class="grid grid-cols-2 gap-3">
              <div>
                <label class="block text-xs font-label-bold text-slate-700 mb-1">联系电话</label>
                <input v-model.trim="modalForm.phone" maxlength="20" class="w-full px-3 py-2 border border-slate-200 rounded-lg focus:ring-1 focus:ring-primary outline-none" />
              </div>
              <div>
                <label class="block text-xs font-label-bold text-slate-700 mb-1">营业时间</label>
                <input v-model.trim="modalForm.businessHours" maxlength="64" class="w-full px-3 py-2 border border-slate-200 rounded-lg focus:ring-1 focus:ring-primary outline-none" placeholder="08:00-22:00" />
              </div>
            </div>
            <div class="grid grid-cols-3 gap-3">
              <div>
                <label class="block text-xs font-label-bold text-slate-700 mb-1">经度 *</label>
                <input v-model.number="modalForm.longitude" min="-180" max="180" type="number" step="0.000001" class="w-full px-3 py-2 border border-slate-200 rounded-lg focus:ring-1 focus:ring-primary outline-none" />
              </div>
              <div>
                <label class="block text-xs font-label-bold text-slate-700 mb-1">纬度 *</label>
                <input v-model.number="modalForm.latitude" min="-90" max="90" type="number" step="0.000001" class="w-full px-3 py-2 border border-slate-200 rounded-lg focus:ring-1 focus:ring-primary outline-none" />
              </div>
              <div>
                <label class="block text-xs font-label-bold text-slate-700 mb-1">排序</label>
                <input v-model.number="modalForm.sort" type="number" class="w-full px-3 py-2 border border-slate-200 rounded-lg focus:ring-1 focus:ring-primary outline-none" />
              </div>
            </div>
            <div class="bg-blue-50 border border-blue-200 rounded-lg p-3 text-xs text-blue-700 flex gap-2">
              <span class="material-symbols-outlined text-sm">info</span>
              <span>{{ showMap ? '可在地图上选点并自动填写地址。' : '请核对地址和经纬度。买家查看的自提距离由这些坐标计算。' }}</span>
            </div>
          </div>
          <div v-if="showMap" ref="modalMapRef" class="w-full h-full min-h-[300px]"></div>
        </div>
        <div class="px-6 py-4 border-t border-slate-100 flex justify-end gap-3 bg-slate-50">
          <button @click="closeModal" class="px-5 py-2 border border-slate-200 rounded-lg text-slate-600 hover:bg-white text-sm">取消</button>
          <button @click="submitModal" :disabled="saving" class="px-6 py-2 bg-primary text-white font-label-bold rounded-lg hover:bg-primary/90 disabled:opacity-50 text-sm">
            {{ saving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, nextTick, onMounted, onBeforeUnmount, watch } from 'vue'
import { statApi } from '@/api/modules/stat'
import { adminShopApi } from '@/api/modules/shop'
import type { AdminPickupPointVO, AdminDeliverySettingVO } from '@/api/types/shop'
import { loadAmap, isAmapKeyConfigured } from '@/utils/amap'
import { toast } from '@/utils/toast'
import Tooltip from '@/components/Tooltip.vue'
import Popconfirm from '@/components/Popconfirm.vue'

const activeTab = ref<'pickup' | 'delivery'>('pickup')
const pickupPoints = ref<AdminPickupPointVO[]>([])
const deliverySetting = ref<Partial<AdminDeliverySettingVO>>({})
const saving = ref(false)

// ===== 地图相关 =====
const rangeMapRef = ref<HTMLDivElement | null>(null)
const modalMapRef = ref<HTMLDivElement | null>(null)
const showMap = ref(isAmapKeyConfigured())
const settingsLoaded = ref(false)
const lng = ref<number>()
const lat = ref<number>()
const serviceRadiusKm = ref<number>()
function validCoordinate(x: unknown, y: unknown) {
  return typeof x === 'number' && Math.abs(x) <= 180 && typeof y === 'number' && Math.abs(y) <= 90
}
const centers = computed(() => pickupPoints.value.filter(p => p.status === 1 && validCoordinate(p.longitude, p.latitude)))
const areaValid = computed(() => settingsLoaded.value && validCoordinate(lng.value, lat.value) &&
  typeof serviceRadiusKm.value === 'number' && serviceRadiusKm.value >= 0.001 && serviceRadiusKm.value <= 50)
function useCenter(point: AdminPickupPointVO) {
  lng.value = point.longitude
  lat.value = point.latitude
}

let AMap: any = null
let rangeMap: any = null
let rangeCircle: any = null
let rangeMarkers: any[] = []
let modalMap: any = null
let modalMarker: any = null
let geocoder: any = null

async function ensureAmap() {
  if (AMap) return AMap
  try {
    AMap = await loadAmap(['AMap.Geocoder'])
    geocoder = new AMap.Geocoder({})
    return AMap
  } catch (e) {
    showMap.value = false
    throw e
  }
}

async function initRangeMap() {
  await nextTick()
  if (!showMap.value || !rangeMapRef.value) return
  try {
    await ensureAmap()
  } catch {
    return
  }
  if (!rangeMapRef.value) return
  rangeMap = new AMap.Map(rangeMapRef.value, { zoom: 12 })
  rangeMap.on('click', (e: any) => {
    lng.value = Number(e.lnglat.getLng().toFixed(6))
    lat.value = Number(e.lnglat.getLat().toFixed(6))
  })
  drawArea()
  refreshRangeMarkers()
}

function drawArea() {
  if (!rangeMap) return
  rangeCircle?.setMap(null)
  if (!areaValid.value) return
  const center = [lng.value, lat.value]
  rangeMap.setCenter(center)
  rangeCircle = new AMap.Circle({
    center, radius: Math.round(serviceRadiusKm.value! * 1000),
    strokeColor: '#2e7d32', strokeOpacity: 0.6, strokeWeight: 2,
    fillColor: '#2e7d32', fillOpacity: 0.12,
  })
  rangeCircle.setMap(rangeMap)
}

function refreshRangeMarkers() {
  if (!rangeMap || !AMap) return
  rangeMarkers.forEach(m => m.setMap(null))
  rangeMarkers = []
  pickupPoints.value.forEach(p => {
    if (validCoordinate(p.longitude, p.latitude)) {
      const marker = new AMap.Marker({
        position: [Number(p.longitude), Number(p.latitude)],
        title: p.name,
      })
      marker.setMap(rangeMap)
      rangeMarkers.push(marker)
    }
  })
}

watch([lng, lat, serviceRadiusKm], drawArea)

watch(pickupPoints, () => refreshRangeMarkers(), { deep: true })

async function saveServiceArea() {
  if (!areaValid.value || saving.value) return
  saving.value = true
  try {
    const serviceArea = { center: [lng.value, lat.value], radius: Math.round(serviceRadiusKm.value! * 1000) }
    await adminShopApi.updateDeliverySetting({ serviceArea })
    deliverySetting.value.serviceArea = serviceArea
    toast.success('配送范围已保存')
  } catch (e) {
    console.warn('保存配送范围失败', e)
    toast.error('保存配送范围失败')
  } finally {
    saving.value = false
  }
}

// ===== Modal =====
type PickupForm = Partial<AdminPickupPointVO> & { id?: number }
const modalOpen = ref(false)
const modalForm = ref<PickupForm>({})

function emptyForm(): PickupForm {
  return { name: '', address: '', phone: '', businessHours: '', status: 1, sort: 0 }
}

async function openCreateModal() {
  modalForm.value = emptyForm()
  modalOpen.value = true
  await initModalMap()
}

async function openEditModal(p: AdminPickupPointVO) {
  modalForm.value = { ...p }
  modalOpen.value = true
  await initModalMap()
}

function closeModal() {
  modalOpen.value = false
  if (modalMap) {
    modalMap.destroy()
    modalMap = null
    modalMarker = null
  }
}

async function initModalMap() {
  await nextTick()
  if (!showMap.value || !modalMapRef.value) return
  try {
    await ensureAmap()
  } catch {
    return
  }
  if (!modalMapRef.value || !modalOpen.value) return
  const { longitude, latitude } = modalForm.value
  const hasPosition = validCoordinate(longitude, latitude)
  const center = hasPosition ? [longitude, latitude] : areaValid.value ? [lng.value, lat.value] : undefined
  modalMap = new AMap.Map(modalMapRef.value, { zoom: 14, center })
  modalMarker = new AMap.Marker({ position: center, draggable: true })
  if (hasPosition) modalMarker.setMap(modalMap)
  modalMap.on('click', (e: any) => {
    setModalPos([e.lnglat.getLng(), e.lnglat.getLat()])
  })
  modalMarker.on('dragend', (e: any) => {
    setModalPos([e.lnglat.getLng(), e.lnglat.getLat()])
  })
}

function setModalPos(lnglat: [number, number]) {
  modalForm.value.longitude = Number(lnglat[0].toFixed(6))
  modalForm.value.latitude = Number(lnglat[1].toFixed(6))
  modalMarker?.setMap(modalMap)
  modalMarker?.setPosition(lnglat)
  // 反向地理编码自动填地址
  if (geocoder) {
    const form = modalForm.value
    const { address, longitude, latitude } = form
    geocoder.getAddress(lnglat, (status: string, result: any) => {
      if (form !== modalForm.value || address !== form.address || longitude !== form.longitude || latitude !== form.latitude) return
      if (status === 'complete' && result.regeocode) {
        modalForm.value.address = result.regeocode.formattedAddress
      }
    })
  }
}

async function submitModal() {
  const f = modalForm.value
  if (!f.name?.trim() || !f.address?.trim()) {
    toast.warning('请填写名称与地址')
    return
  }
  if (!validCoordinate(f.longitude, f.latitude)) {
    toast.warning('请填写有效的经度和纬度')
    return
  }
  saving.value = true
  try {
    const isEdit = !!f.id
    if (f.id) {
      await adminShopApi.updatePickupPoint(f.id, f)
    } else {
      await adminShopApi.createPickupPoint(f as Omit<AdminPickupPointVO, 'id'>)
    }
    closeModal()
    await loadPickupPoints()
    toast.success(isEdit ? '自提点已更新' : '自提点已创建')
  } catch (e) {
    console.warn('保存自提点失败', e)
    toast.error('保存失败，请稍后重试')
  } finally {
    saving.value = false
  }
}

// ===== 数据加载 =====
async function loadPickupPoints() {
  try {
    pickupPoints.value = await adminShopApi.pickupPointList()
  } catch (e) {
    console.warn('加载自提点失败', e)
  }
}

async function loadDeliverySetting() {
  try {
    deliverySetting.value = (await adminShopApi.deliverySetting()) || {}
    const sa: any = deliverySetting.value.serviceArea
    if (Array.isArray(sa?.center)) {
      lng.value = sa.center[0]
      lat.value = sa.center[1]
    }
    if (sa?.radius > 0) serviceRadiusKm.value = Number(sa.radius) / 1000
    settingsLoaded.value = true
  } catch (e) {
    toast.error('配送设置加载失败，请刷新重试')
  }
}

async function saveDeliverySetting() {
  const { minOrderAmount, baseFee, freeAmount } = deliverySetting.value
  if (![minOrderAmount, baseFee, freeAmount].every(n => /^\d{1,8}(\.\d{1,2})?$/.test(String(n)))) {
    toast.warning('请输入非负金额，最多保留两位小数')
    return
  }
  saving.value = true
  try {
    await adminShopApi.updateDeliverySetting({ minOrderAmount, baseFee, freeAmount })
    toast.success('定价已更新')
  } catch (e) {
    toast.error('定价保存失败，请检查填写内容')
  } finally {
    saving.value = false
  }
}

async function doDeletePickupPoint(id: number) {
  try {
    await adminShopApi.deletePickupPoint(id)
    await loadPickupPoints()
    toast.success('自提点已删除')
  } catch (e) {
    console.warn('删除自提点失败', e)
    toast.error('删除失败，请稍后重试')
  }
}

const pointIcons = ['location_on', 'warehouse', 'shopping_basket', 'store', 'apartment']
const pointIconBgs = ['bg-green-50', 'bg-amber-50', 'bg-blue-50', 'bg-purple-50', 'bg-orange-50']
const pointIconColors = ['text-green-700', 'text-amber-600', 'text-blue-600', 'text-purple-600', 'text-orange-600']

function getPointIcon(index: number) { return pointIcons[index % pointIcons.length] }
function getPointIconBg(index: number) { return pointIconBgs[index % pointIconBgs.length] }
function getPointIconColor(index: number) { return pointIconColors[index % pointIconColors.length] }

const shipping = ref<{ completed: number; orders: number }>()
onMounted(async () => {
  statApi.shipping().then(data => { shipping.value = data }).catch(() => toast.error('配送统计加载失败'))
  await Promise.all([loadPickupPoints(), loadDeliverySetting()])
  initRangeMap()
})

onBeforeUnmount(() => {
  if (rangeMap) rangeMap.destroy()
  if (modalMap) modalMap.destroy()
})
</script>
