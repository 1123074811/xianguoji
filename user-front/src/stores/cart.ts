import { defineStore } from 'pinia';
import { ref, computed } from 'vue';
import { cartApi } from '@/api/modules/cart';
import type { CartItemVO } from '@/api/types/cart';

export const useCartStore = defineStore('cart', () => {
  const items = ref<CartItemVO[]>([]);
  const totalAmount = ref('0.00');
  const discountAmount = ref('0.00');
  const promotionTip = ref('');
  const count = ref(0);

  const totalCount = computed(() => count.value);
  const totalPrice = computed(() => {
    const cents = Math.round(Number(totalAmount.value) * 100) - Math.round(Number(discountAmount.value || 0) * 100);
    return (Math.max(0, cents) / 100).toFixed(2);
  });
  const selectedItems = computed(() => items.value.filter(i => i.selected === 1));

  async function refreshList() {
    const data = await cartApi.list();
    items.value = data.items;
    totalAmount.value = data.totalAmount;
    discountAmount.value = data.discountAmount;
    promotionTip.value = data.promotionTip;
    count.value = data.items.reduce((s, i) => s + i.quantity, 0);
  }

  async function refreshCount() {
    // 角标加载失败不能中断页面浏览或让已成功的加购操作报错。
    try {
      count.value = await cartApi.count();
    } catch {
      count.value = 0;
    }
  }

  async function addToCart(skuId: number, quantity = 1) {
    await cartApi.add({ skuId, quantity });
    // 刷新真实明细供列表和选购面板展示。写入成功后，刷新失败也不要重复提交。
    try { await refreshList(); } catch { await refreshCount(); }
  }

  async function updateQty(id: number, quantity: number) {
    await cartApi.updateQuantity(id, quantity);
    await refreshList();
  }

  async function setSelected(ids: number[], selected: 0 | 1) {
    await cartApi.updateSelected({ ids, selected });
    await refreshList();
  }

  async function remove(id: number) {
    await cartApi.delete(id);
    await refreshList();
  }

  async function removeMany(ids: number[]) {
    try {
      for (let i = 0; i < ids.length; i += 200) {
        await cartApi.removeMany(ids.slice(i, i + 200));
      }
    } finally {
      await refreshList();
    }
  }

  async function clear() {
    await cartApi.clear();
    await refreshList();
  }

  return {
    items, totalAmount, discountAmount, promotionTip, count,
    totalCount, totalPrice, selectedItems,
    refreshList, refreshCount, addToCart, updateQty, setSelected, remove, removeMany, clear,
  };
});
