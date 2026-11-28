import styles from './PlatformsSettingsPage.module.css'
import {
  CreatePlatformForm,
  EditPlatformButton,
  RemovePlatformButton
} from '@/features/manage-platforms'
import { PlatformRow, usePlatforms } from '@/entities/platform'
import { LoadingState } from '@/shared'

export function PlatformsSettingsPage() {
  const { data: platforms = [], isLoading, isError, isSuccess } = usePlatforms()

  return (
    <div className={styles.container}>
      <div className={styles.list}>
        {isLoading && <LoadingState variant='section' label='Загружаем платформы...' />}
        {isError && <p className={styles.placeholder}>Не удалось загрузить платформы</p>}
        {isSuccess && platforms.length === 0 ? (
          <p className={styles.placeholder}>Ничего не найдено</p>
        ) : (
          platforms.map(platform => (
            <PlatformRow key={platform.id} platform={platform}>
              <EditPlatformButton platform={platform} />
              <RemovePlatformButton platformId={platform.id} />
            </PlatformRow>
          ))
        )}
      </div>
      <div className={styles.forms}>
        <CreatePlatformForm />
      </div>
    </div>
  )
}
