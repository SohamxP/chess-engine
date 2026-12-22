import { createRouter, createWebHistory } from 'vue-router';

export const router = createRouter({
  history: createWebHistory(),
  scrollBehavior(_to, _from, savedPosition) {
    return savedPosition ?? { top: 0 };
  },
  routes: [
    {
      path: '/',
      name: 'landing',
      component: () => import('@/pages/LandingPage.vue'),
      meta: { title: 'PlySense — Chess Improvement & Engine Engineering Showcase' },
    },
    {
      path: '/play',
      name: 'play',
      component: () => import('@/pages/PlayPage.vue'),
      meta: { title: 'Play — PlySense Java Engine' },
    },
    {
      path: '/review/:id?',
      name: 'review',
      component: () => import('@/pages/ReviewPage.vue'),
      meta: { title: 'Game Review — PlySense' },
    },
    {
      path: '/games',
      name: 'games',
      component: () => import('@/pages/SavedGamesPage.vue'),
      meta: { title: 'My Games — PlySense' },
    },
    {
      path: '/practice',
      name: 'practice',
      component: () => import('@/pages/PracticePage.vue'),
      meta: { title: 'Decision Lab — PlySense' },
    },
    {
      path: '/patterns',
      name: 'patterns',
      component: () => import('@/pages/PatternsPage.vue'),
      meta: { title: 'Personal Mistake Patterns — PlySense' },
    },
    {
      path: '/lab',
      name: 'lab',
      component: () => import('@/pages/LabHubPage.vue'),
      meta: { title: 'Engineering Lab — PlySense' },
    },
    {
      path: '/lab/search',
      name: 'lab-search',
      component: () => import('@/pages/SearchBitboardLabPage.vue'),
      props: { initialTab: 'search' },
      meta: { title: 'Search Algorithms Lab — PlySense' },
    },
    {
      path: '/lab/bitboards',
      name: 'lab-bitboards',
      component: () => import('@/pages/SearchBitboardLabPage.vue'),
      props: { initialTab: 'bitboards' },
      meta: { title: 'Bitboard Inspector Lab — PlySense' },
    },
    {
      path: '/lab/jvm',
      name: 'lab-jvm',
      component: () => import('@/pages/JvmTtLabPage.vue'),
      meta: { title: 'JVM & Transposition Table Lab — PlySense' },
    },
    {
      path: '/lab/strength',
      name: 'lab-strength',
      component: () => import('@/pages/StrengthParallelLabPage.vue'),
      meta: { title: 'Playing Strength & Parallel Search Lab — PlySense' },
    },
    {
      path: '/lab/architecture',
      name: 'lab-architecture',
      component: () => import('@/pages/ArchitectureLabPage.vue'),
      meta: { title: 'Serving Infrastructure & Architecture Lab — PlySense' },
    },
    {
      path: '/:pathMatch(.*)*',
      name: 'not-found',
      component: () => import('@/pages/NotFoundPage.vue'),
      meta: { title: 'Not Found — PlySense' },
    },
  ],
});

router.afterEach((to) => {
  if (typeof document !== 'undefined' && typeof to.meta.title === 'string') {
    document.title = to.meta.title;
  }
});
