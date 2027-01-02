import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  { path: '/login', component: () => import('../views/Login.vue') },
  {
    path: '/',
    component: () => import('../views/Layout.vue'),
    meta: { requiresAuth: true },
    children: [
      { path: '', redirect: '/dashboard' },
      { path: 'categories', component: () => import('../views/Categories.vue') },
      { path: 'attributes', component: () => import('../views/Attributes.vue') },
      { path: 'shops', component: () => import('../views/Shops.vue') },
      { path: 'refunds', component: () => import('../views/Refunds.vue') },
      { path: 'audit', component: () => import('../views/Audit.vue') },
      { path: 'dashboard', component: () => import('../views/Dashboard.vue') }
    ]
  }
]

const router = createRouter({ history: createWebHistory(), routes })
router.beforeEach((to) => {
  if (to.matched.some(r => r.meta.requiresAuth)) {
    try {
      const raw = localStorage.getItem('tb_auth_admin')
      if (!raw || !JSON.parse(raw).token) return '/login'
    } catch (e) {
      return '/login'
    }
  }
  return true
})
export default router
