import { TextSkeleton as SkeletonRows, type TextSkeletonProps as SkeletonRowsProps } from '@tpu/ui'
import clsx from 'clsx'
import styles from '../Skeleton.module.css'

export interface TextSkeletonProps extends SkeletonRowsProps {
  filled?: boolean
}

export function TextSkeleton({ filled, className, ...props }: TextSkeletonProps) {
  return (
    <SkeletonRows
      className={clsx(styles.skeleton, filled && styles.filled, className)}
      {...props}
    />
  )
}
