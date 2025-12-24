'use client';

import { useNotifications } from '../../../lib/hooks/useNotifications';
import NotificationCard from './NotificationCard';
import Button from '../common/Button';

interface NotificationListProps {
  caseId?: number;
}

export default function NotificationList({ caseId }: NotificationListProps) {
  const {
    notifications,
    loading,
    error,
    unreadCount,
    isRefreshing,
    refresh,
    markAsRead,
    markAllAsRead,
  } = useNotifications({
    caseId,
    autoRefreshInterval: 30000,
    refreshOnFocus: true,
  });

  if (loading) {
    return (
      <div className="flex items-center justify-center py-12">
        <div className="text-center">
          <svg
            className="animate-spin h-8 w-8 text-blue-600 mx-auto mb-4"
            xmlns="http://www.w3.org/2000/svg"
            fill="none"
            viewBox="0 0 24 24"
          >
            <circle
              className="opacity-25"
              cx="12"
              cy="12"
              r="10"
              stroke="currentColor"
              strokeWidth="4"
            />
            <path
              className="opacity-75"
              fill="currentColor"
              d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z"
            />
          </svg>
          <p className="text-gray-600">Loading notifications...</p>
        </div>
      </div>
    );
  }

  if (error) {
    return (
      <div className="bg-red-50 border border-red-200 rounded-lg p-6 text-center">
        <p className="text-red-800 mb-4">{error}</p>
        <Button onClick={() => refresh()} variant="primary" size="sm">
          Try Again
        </Button>
      </div>
    );
  }

  if (notifications.length === 0) {
    return (
      <div className="bg-gray-50 border border-gray-200 rounded-lg p-12 text-center">
        <svg
          className="w-16 h-16 text-gray-400 mx-auto mb-4"
          fill="none"
          stroke="currentColor"
          viewBox="0 0 24 24"
        >
          <path
            strokeLinecap="round"
            strokeLinejoin="round"
            strokeWidth={2}
            d="M15 17h5l-1.405-1.405A2.032 2.032 0 0118 14.158V11a6.002 6.002 0 00-4-5.659V5a2 2 0 10-4 0v.341C7.67 6.165 6 8.388 6 11v3.159c0 .538-.214 1.055-.595 1.436L4 17h5m6 0v1a3 3 0 11-6 0v-1m6 0H9"
          />
        </svg>
        <p className="text-gray-600 text-lg font-medium mb-2">No notifications</p>
        <p className="text-gray-500 text-sm">
          You'll receive notifications here when your monitored cases are updated.
        </p>
      </div>
    );
  }

  // Unread count is already calculated by hook (case-specific if caseId provided)
  const displayUnreadCount = unreadCount;

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between mb-4">
        <div className="flex items-center gap-2">
          {displayUnreadCount > 0 ? (
            <p className="text-sm text-gray-600">
              {displayUnreadCount} unread notification{displayUnreadCount !== 1 ? 's' : ''}
            </p>
          ) : (
            <p className="text-sm text-gray-600">All notifications read</p>
          )}
          {isRefreshing && (
            <svg
              className="w-4 h-4 text-blue-600 animate-spin"
              fill="none"
              stroke="currentColor"
              viewBox="0 0 24 24"
            >
              <path
                strokeLinecap="round"
                strokeLinejoin="round"
                strokeWidth={2}
                d="M4 4v5h.582m15.356 2A8.001 8.001 0 004.582 9m0 0H9m11 11v-5h-.581m0 0a8.003 8.003 0 01-15.357-2m15.357 2H15"
              />
            </svg>
          )}
        </div>
        <div className="flex gap-2">
          <button
            onClick={() => refresh()}
            disabled={isRefreshing}
            className="px-3 py-1.5 text-xs font-medium text-gray-700 bg-white border border-gray-300 rounded-md hover:bg-gray-50 focus:outline-none focus:ring-2 focus:ring-blue-500 focus:ring-offset-2 disabled:opacity-50 disabled:cursor-not-allowed transition-opacity"
            title="Refresh notifications"
          >
            <svg
              className={`w-4 h-4 inline-block mr-1 ${isRefreshing ? 'animate-spin' : ''}`}
              fill="none"
              stroke="currentColor"
              viewBox="0 0 24 24"
            >
              <path
                strokeLinecap="round"
                strokeLinejoin="round"
                strokeWidth={2}
                d="M4 4v5h.582m15.356 2A8.001 8.001 0 004.582 9m0 0H9m11 11v-5h-.581m0 0a8.003 8.003 0 01-15.357-2m15.357 2H15"
              />
            </svg>
            Refresh
          </button>
          {displayUnreadCount > 0 && (
            <Button
              onClick={() => markAllAsRead().catch(() => {})}
              variant="outline"
              size="sm"
              disabled={isRefreshing}
            >
              Mark all as read
            </Button>
          )}
        </div>
      </div>

      <div className="space-y-3">
        {notifications.map((notification) => (
          <NotificationCard
            key={notification.id}
            notification={notification}
            onMarkAsRead={(id) => markAsRead(id).catch(() => {})}
          />
        ))}
      </div>
    </div>
  );
}

