import { createApp } from "vue";
import { createPinia } from "pinia";
import { createRouter, createWebHashHistory } from "vue-router";
import App from "./App.vue";
import Home from "./Home.vue";
import Account from "./Account.vue";
import Detail from "./Detail.vue";
import Records from "./Records.vue";
import Explore from "./Explore.vue";
import Chat from "./Chat.vue";
import { useApp } from "./store";
import "./style.css";
const routes = [
  { path: "/place-commute", component: () => import("./PlaceCommute.vue"), meta: { auth: true } },
  { path: "/", component: Home },
  { path: "/login", component: Account },
  { path: "/account", component: Account, meta: { auth: true } },
  { path: "/commute", component: Account, meta: { auth: true } },
  { path: "/plans/:id", component: Detail, meta: { auth: true } },
  { path: "/records", component: Records, meta: { auth: true } },
  { path: "/explore", component: Explore, meta: { auth: true } },
  { path: "/chat", component: Chat, meta: { auth: true } },
  { path: "/:pathMatch(.*)*", redirect: "/" },
];
const app = createApp(App);
app.use(createPinia());
const store = useApp(),
  router = createRouter({
    history: createWebHashHistory(),
    routes,
    scrollBehavior: () => ({ top: 0 }),
  });
const initialized = store.init();
router.beforeEach(async (to) => {
  store.routeLoading = true;
  await initialized;
  if (to.meta.auth && !store.user)
    return { path: "/login", query: { next: to.fullPath } };
});
router.afterEach(() => {
  setTimeout(() => {
    store.routeLoading = false;
  }, 160);
});
app.use(router).mount("#app");
