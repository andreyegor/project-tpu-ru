import clsx from 'clsx'
import type { CSSProperties, HTMLAttributes } from 'react'
import styles from './TextSkeleton.module.css'

export interface TextSkeletonProps extends HTMLAttributes<HTMLDivElement> {
  rows?: number
  width?: CSSProperties['width']
  height?: CSSProperties['height']
}

export function TextSkeleton({
  rows = 1,
  className,
  width,
  height,
  style,
  ...props
}: TextSkeletonProps) {
  const inlineStyle: CSSProperties = {
    ...style,
    ...(width !== undefined ? { width } : {}),
    ...(height !== undefined ? { height } : {})
  }

  return Array.from({ length: rows }, (_, i) => (
    <div
      aria-hidden="true"
      className={clsx(styles.text, i + 1 === rows && styles.short, className)}
      style={inlineStyle}
      key={i}
      {...props}
    />
  ))
}
