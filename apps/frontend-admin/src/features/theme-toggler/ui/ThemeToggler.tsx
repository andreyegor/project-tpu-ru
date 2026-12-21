import { useEffect, useState } from 'react'
import styles from './ThemeToggler.module.css'
import DarkThemeIcon from '../assets/dark-theme.svg?react'
import LightThemeIcon from '../assets/light-theme.svg?react'

const THEME_STORAGE_KEY = 'tpu-admin-theme'

type ThemeMode = 'dark' | 'light'

function getInitialTheme(): ThemeMode {
  const saved = localStorage.getItem(THEME_STORAGE_KEY)
  if (saved === 'light' || saved === 'dark') return saved
  return document.documentElement.classList.contains('theme-light') ? 'light' : 'dark'
}

export function applyTheme(theme: ThemeMode) {
  const root = document.documentElement
  root.classList.remove('theme-dark', 'theme-light')
  root.classList.add(theme === 'light' ? 'theme-light' : 'theme-dark')
  localStorage.setItem(THEME_STORAGE_KEY, theme)
}

export function ThemeToggler() {
  const [theme, setTheme] = useState<ThemeMode>(getInitialTheme)

  useEffect(() => {
    applyTheme(theme)
  }, [theme])

  const isDark = theme === 'dark'
  const ThemeIcon = isDark ? LightThemeIcon : DarkThemeIcon

  return (
    <button
      type='button'
      className={styles.button}
      onClick={() => setTheme(prev => (prev === 'dark' ? 'light' : 'dark'))}
      aria-label='Переключить тему'
      title={isDark ? 'Светлая тема' : 'Тёмная тема'}
    >
      <ThemeIcon className={styles.icon} />
    </button>
  )
}
