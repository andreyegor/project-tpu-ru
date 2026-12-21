import s1 from './ImageSkeleton.module.css'
import s2 from '../Skeleton.module.css'
import clsx from 'clsx'
import type { CSSProperties, HTMLAttributes } from 'react'

export interface ImageSkeletonProps extends HTMLAttributes<HTMLDivElement> {
  filled?: boolean
  className?: string
  width?: string | number
  height?: string | number
  borderRadius?: string | number
}

export function ImageSkeleton({
  filled,
  className,
  width,
  height,
  borderRadius,
  style,
  ...props
}: ImageSkeletonProps) {
  const inlineStyle: CSSProperties = {
    ...style,
    ...(width !== undefined ? { width } : {}),
    ...(height !== undefined ? { height } : {}),
    ...(borderRadius !== undefined ? { borderRadius } : {}),
  }

  return (
    <div
      aria-hidden="true"
      className={clsx(s2.skeleton, filled && s2.filled, s1.image, className)}
      style={inlineStyle}
      {...props}
    />
  )
}
