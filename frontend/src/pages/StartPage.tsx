import { Navigate } from 'react-router'
import { useSubscriptions } from '@/groups/subscriptionState'

/**
 * The start page (spec 021): the newest articles when a group is subscribed, otherwise the
 * discover view, where the first groups are found. Until the subscriptions are known, nothing is
 * shown, so the page does not open one view and then jump to the other.
 */
export function StartPage() {
  const subscriptions = useSubscriptions()
  if (subscriptions.data === undefined && !subscriptions.isError) {
    return null
  }
  const subscribed = (subscriptions.data?.length ?? 0) > 0
  return <Navigate to={subscribed ? '/newest' : '/discover'} replace />
}
