import { TextSkeleton as SkeletonRows, type TextSkeletonProps } from '@tpu/ui'
import styles from '../Skeleton.module.css'

export function TextSkeleton({ className, rows }: Pick<TextSkeletonProps, 'className' | 'rows'>) {
  return <SkeletonRows rows={rows} className={`${styles.skeleton} ${className ?? ''}`} />
}
