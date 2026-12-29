export function openGroupOrders() {
  uni.setStorageSync('orderActiveTab', 'groupbuy');
  uni.$emit('order:setTab', 'groupbuy');
  uni.switchTab({ url: '/pages/order/order' });
}

export function startGroup(activityId: number, loggedIn: boolean) {
  const route = loggedIn ? '/pagesB/checkout/index?groupBuyActivityId=' : '/pages/login/login?launch=';
  uni.navigateTo({url: route + activityId});
}
