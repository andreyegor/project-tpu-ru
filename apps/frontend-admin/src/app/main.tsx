import { createRoot } from 'react-dom/client'
import App from './App.tsx'

const savedTheme = localStorage.getItem('tpu-admin-theme')
document.documentElement.classList.add(savedTheme === 'light' ? 'theme-light' : 'theme-dark')

createRoot(document.getElementById('root')!).render(<App />)
