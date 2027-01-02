import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  { path: '/login', component: () => import('../views/Login.vue') },
  { path: '/shop', component: () => import('../views/Shop.vue'), meta: { requiresAuth: true } },
  { path: '/products', component: () => import('../views/ProductList.vue'), meta: { requiresAuth: true } },
  { path: '/products/new', component: () => import('../views/ProductEdit.vue'), meta: { requiresAuth: true } },
  { path: '/products/:spuId/edit', component: () => import('../views/ProductEdit.vue'), meta: { requiresAuth: true } },
  { path: '/orders', component: () => import('../views/OrderList.vue'), meta: { requiresAuth: true } },
  { path: '/orders/:orderNo/logistics', component: () => import('../views/Logistics.vue'), meta: { requiresAuth: true } },
  { path: '/refunds', component: () => import('../views/RefundList.vue'), meta: { requiresAuth: true } },
  { path: '/messages', component: () => import('../views/Messages.vue'), meta: { requiresAuth: true } },
  { path: '/', redirect: '/shop' }
]

const router = createRouter({ history: createWebHistory(), routes })
router.beforeEach((to) => {
  if (to.meta.requiresAuth) {
    try {
      const raw = localStorage.getItem('tb_auth_merchant')
      if (!raw || !JSON.parse(raw).token) return '/login'
    } catch (e) {
      return '/login'
    }
  }
  return true
})
export default router
