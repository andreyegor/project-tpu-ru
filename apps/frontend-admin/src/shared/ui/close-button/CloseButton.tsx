import type { ComponentPropsWithoutRef } from 'react'
import styles from './CloseButton.module.css'

export function CloseButton({
  className,
  type = 'button',
  ...props
}: Omit<ComponentPropsWithoutRef<'button'>, 'children'>) {
  return <button type={type} className={`${styles.button} ${className ?? ''}`} {...props} />
}
