import styles from './PlatformsSettingsPage.module.css'
import {
  CreatePlatformForm,
  EditPlatformButton,
  RemovePlatformButton
} from '@/features/manage-platforms'
import { PlatformRow, usePlatforms } from '@/entities/platform'
import { EmptyState, LoadingState } from '@/shared'

export function PlatformsSettingsPage() {
  const { data: platforms = [], isLoading, isError, isSuccess } = usePlatforms()

  return (
    <div className={styles.container}>
      <div className={styles.list}>
        {isLoading && <LoadingState variant='section' label='Загружаем платформы...' />}
        {isError && <EmptyState tone='error' title='Не удалось загрузить платформы' hint='Обновите страницу или попробуйте позже' />}
        {isSuccess && platforms.length === 0 ? (
          <EmptyState title='Платформ пока нет' />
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
