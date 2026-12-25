import { createRouter, createWebHistory } from 'vue-router'
import { useAuth } from '../stores/auth'
export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/account', meta: { layout: 'workspace', workspace: 'account' } },
    ...['login', 'register', 'forgot-password', 'reset-password', 'verify-email'].map((name) => ({
      path: '/' + name,
      component: () => import('../views/AuthView.vue'),
      meta: { titleKey: 'page.' + name, layout: 'auth' },
    })),
    {
      path: '/status',
      component: () => import('../views/StatusView.vue'),
      meta: { titleKey: 'page.status', layout: 'centered', wide: true },
    },
    {
      path: '/consent',
      component: () => import('../views/ConsentView.vue'),
      meta: { auth: true, titleKey: 'page.consent', layout: 'centered' },
    },
    {
      path: '/account/:section?',
      component: () => import('../views/AccountView.vue'),
      meta: { auth: true, titleKey: 'page.account', layout: 'workspace', workspace: 'account' },
    },
    {
      path: '/games',
      component: () => import('../views/GameHubView.vue'),
      meta: { titleKey: 'page.games', layout: 'centered', wide: true, lobby: true },
    },
    {
      path: '/games/:slug',
      component: () => import('../views/GameDetailView.vue'),
      meta: { titleKey: 'page.gameDetail', layout: 'centered', wide: true, lobby: true },
    },
    {
      path: '/play/:slug',
      component: () => import('../views/GamePlayerView.vue'),
      meta: { auth: true, titleKey: 'page.gamePlay', layout: 'game' },
    },
    {
      path: '/admin/games/docs',
      component: () => import('../views/AdminGameDocsView.vue'),
      meta: {
        auth: true,
        admin: true,
        titleKey: 'page.adminGameDocs',
        layout: 'workspace',
        workspace: 'admin',
        navSection: 'games',
      },
    },
    {
      path: '/admin/:section(users|applications|games|audit|announcements|settings)',
      component: () => import('../views/AdminView.vue'),
      meta: { auth: true, admin: true, titleKey: 'page.admin', layout: 'workspace', workspace: 'admin' },
    },
    {
      path: '/forbidden',
      component: () => import('../views/ErrorView.vue'),
      meta: { titleKey: 'page.forbidden', layout: 'centered' },
    },
    {
      path: '/:pathMatch(.*)*',
      component: () => import('../views/ErrorView.vue'),
      meta: { titleKey: 'page.notFound', layout: 'centered' },
    },
  ],
})
router.beforeEach(async (to) => {
  if (to.meta.auth) {
    const auth = useAuth()
    await auth.load()
    if (!auth.user) return { path: '/login', query: to.meta.layout === 'game' ? { next: to.path } : {} }
    if (to.meta.admin && auth.user.role !== 'ADMIN') return '/forbidden'
  }
})
