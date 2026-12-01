import type { ReactNode } from 'react'
import { AlertTriangle, Inbox } from 'lucide-react'

export function EmptyState({
  icon,
  title,
  description,
  action,
  display = false,
}: {
  icon?: ReactNode
  title: string
  description?: string
  action?: ReactNode
  display?: boolean
}) {
  return (
    <div className="state-block">
      <div className="state-icon">{icon ?? <Inbox size={24} strokeWidth={1.75} />}</div>
      <h3 className={display ? 'state-title-display' : 'state-title'}>{title}</h3>
      {description ? <p className="state-desc">{description}</p> : null}
      {action ? <div className="mt-4">{action}</div> : null}
    </div>
  )
}

export function ErrorState({
  title,
  description,
  action,
}: {
  title: string
  description?: string
  action?: ReactNode
}) {
  return (
    <div className="state-block">
      <div className="state-icon" data-tone="danger">
        <AlertTriangle size={22} strokeWidth={1.75} />
      </div>
      <h3 className="state-title">{title}</h3>
      {description ? <p className="state-desc">{description}</p> : null}
      {action ? <div className="mt-4">{action}</div> : null}
    </div>
  )
}
