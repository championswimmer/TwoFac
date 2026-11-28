import { ViteSSG } from 'vite-ssg'
import App from './App.vue'
import { routes, scrollBehavior } from './router'
import '@fortawesome/fontawesome-free/css/all.min.css'
import '@fontsource/epilogue/400.css'
import '@fontsource/epilogue/500.css'
import '@fontsource/epilogue/600.css'
import '@fontsource/epilogue/700.css'
import '@fontsource/dm-mono/400.css'
import '@fontsource/dm-mono/500.css'
import './style.css'

export const createApp = ViteSSG(
  App,
  {
    routes,
    scrollBehavior,
  },
  () => {
    // Shared app setup lives here for both client hydration and SSG.
  },
)
