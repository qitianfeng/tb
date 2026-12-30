import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  { path: '/login', component: () => import('../views/Login.vue') },
  { path: '/register', component: () => import('../views/Register.vue') },
  { path: '/', component: () => import('../views/Home.vue') },
  { path: '/search', component: () => import('../views/Search.vue') },
  { path: '/product/:spuId', component: () => import('../views/ProductDetail.vue') },
  { path: '/cart', component: () => import('../views/Cart.vue'), meta: { requiresAuth: true } },
  { path: '/checkout', component: () => import('../views/Checkout.vue'), meta: { requiresAuth: true } },
  { path: '/pay/:paymentNo', component: () => import('../views/Pay.vue'), meta: { requiresAuth: true } },
  { path: '/orders', component: () => import('../views/OrderList.vue'), meta: { requiresAuth: true } },
  { path: '/orders/:orderNo', component: () => import('../views/OrderDetail.vue'), meta: { requiresAuth: true } },
  { path: '/orders/:orderNo/refund', component: () => import('../views/RefundApply.vue'), meta: { requiresAuth: true } },
  { path: '/orders/:orderNo/logistics', component: () => import('../views/Logistics.vue'), meta: { requiresAuth: true } },
  { path: '/messages', component: () => import('../views/Messages.vue'), meta: { requiresAuth: true } }
]

const router = createRouter({ history: createWebHistory(), routes })
router.beforeEach((to) => {
  if (to.meta.requiresAuth) {
    try {
      const raw = localStorage.getItem('tb_auth_buyer')
      if (!raw || !JSON.parse(raw).token) return '/login'
    } catch (e) {
      return '/login'
    }
  }
  return true
})
export default router
