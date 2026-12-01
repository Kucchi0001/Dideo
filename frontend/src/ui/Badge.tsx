import type { HTMLAttributes, ReactNode } from 'react'
import { cn } from '@/lib/cn'

type Tone = 'neutral' | 'accent' | 'ok' | 'warn' | 'danger'

export interface BadgeProps extends HTMLAttributes<HTMLSpanElement> {
  tone?: Tone
  icon?: ReactNode
}

export function Badge({ tone = 'neutral', icon, className, children, ...rest }: BadgeProps) {
  return (
    <span className={cn('badge', `badge-${tone}`, className)} {...rest}>
      {icon}
      {children}
    </span>
  )
}

export interface ChipProps extends HTMLAttributes<HTMLButtonElement> {
  active?: boolean
}

export function Chip({ active = false, className, children, ...rest }: ChipProps) {
  return (
    <button type="button" data-active={active || undefined} className={cn('chip', className)} {...rest}>
      {children}
    </button>
  )
}
