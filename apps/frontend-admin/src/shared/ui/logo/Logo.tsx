import styles from './Logo.module.css'
import LogoIcon from './assets/tpu.svg?react'

export function Logo() {
  return (
    <div className={styles.container}>
      <LogoIcon className={styles.logo} />
      <div className={styles.text}>
        <p className={styles.title}>Витрина ТПУ</p>
        <p className={styles.subtitle}>Администрирование</p>
      </div>
    </div>
  )
}
