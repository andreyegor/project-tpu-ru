import { Link } from 'react-router-dom'
import styles from './NotFoundPage.module.css'
import { ROUTES } from '@/shared'

export const NotFoundPage = () => {
  return (
    <main className={styles.container}>
      <div className={styles.box}>
        <span className={styles.code}>404</span>
        <h1>Страница не найдена</h1>
        <p className={styles.hint}>Запрошенный адрес не существует или был перемещён.</p>
        <Link className={styles.link} to={ROUTES.MAIN}>
          На главную
        </Link>
      </div>
    </main>
  )
}
