import { createApp } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import App from './App.vue'
import Home from './Home.vue'
import Explore from './Explore.vue'
import SearchPage from './SearchPage.vue'
import Entity from './Entity.vue'
import Relations from './Relations.vue'
import './style.css'

const router = createRouter({
  history: createWebHistory(import.meta.env.BASE_URL),
  routes: [
    {path:'/', component:Home}, {path:'/graph', component:Explore},
    {path:'/search', component:SearchPage}, {path:'/entity/:id', component:Entity},
    {path:'/relations', component:Relations}, {path:'/:pathMatch(.*)*', redirect:'/'}
  ],
  scrollBehavior: () => ({top:0})
})
createApp(App).use(router).mount('#app')
