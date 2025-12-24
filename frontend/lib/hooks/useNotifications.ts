import { useState, useEffect, useCallback, useRef } from 'react';
import { notificationsApi, type Notification } from '../api/notifications';

interface UseNotificationsOptions {
  caseId?: number;
  autoRefreshInterval?: number; // in milliseconds, default 30000
  refreshOnFocus?: boolean; // default true
}

interface UseNotificationsReturn {
  notifications: Notification[];
  loading: boolean;
  error: string | null;
  unreadCount: number;
  isRefreshing: boolean;
  refresh: () => Promise<void>;
  markAsRead: (id: number) => Promise<void>;
  markAllAsRead: () => Promise<void>;
  markAsUnread: (id: number) => Promise<void>;
}

export function useNotifications(options: UseNotificationsOptions = {}): UseNotificationsReturn {
  const {
    caseId,
    autoRefreshInterval = 30000,
    refreshOnFocus = true,
  } = options;

  const [notifications, setNotifications] = useState<Notification[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [isRefreshing, setIsRefreshing] = useState(false);
  
  // Track pending operations to prevent duplicate requests
  const pendingOperationsRef = useRef<Set<number>>(new Set());
  const isRefreshingRef = useRef(false);

  const loadNotifications = useCallback(async (showLoading = true, isBackgroundRefresh = false) => {
    // Prevent concurrent loads
    if (isBackgroundRefresh && isRefreshingRef.current) {
      return;
    }

    if (showLoading) {
      setLoading(true);
    } else if (isBackgroundRefresh) {
      setIsRefreshing(true);
      isRefreshingRef.current = true;
    }
    
    setError(null);
    
    try {
      const data = caseId
        ? await notificationsApi.getCaseNotifications(caseId)
        : await notificationsApi.getNotifications();
      
      setNotifications(data);
    } catch (err: any) {
      setError(err.message || 'Failed to load notifications');
      console.error('Error loading notifications:', err);
    } finally {
      if (showLoading) {
        setLoading(false);
      }
      if (isBackgroundRefresh) {
        setIsRefreshing(false);
        isRefreshingRef.current = false;
      }
    }
  }, [caseId]);

  const refresh = useCallback(async () => {
    await loadNotifications(false, true);
  }, [loadNotifications]);

  const markAsRead = useCallback(async (id: number) => {
    // Prevent duplicate operations
    if (pendingOperationsRef.current.has(id)) {
      return;
    }
    
    pendingOperationsRef.current.add(id);
    
    try {
      await notificationsApi.markAsRead(id);
      // Always refetch from backend to ensure sync
      await loadNotifications(false, true);
    } catch (err: any) {
      console.error('Error marking notification as read:', err);
      // Refetch on error to ensure we have correct state
      await loadNotifications(false, true);
      throw err;
    } finally {
      pendingOperationsRef.current.delete(id);
    }
  }, [loadNotifications]);

  const markAllAsRead = useCallback(async () => {
    const unreadNotifications = notifications.filter((n) => !n.read);
    
    if (unreadNotifications.length === 0) {
      return;
    }

    // Prevent duplicate operations
    const operationKey = -1; // Use -1 for "mark all"
    if (pendingOperationsRef.current.has(operationKey)) {
      return;
    }
    
    pendingOperationsRef.current.add(operationKey);
    
    try {
      await Promise.all(unreadNotifications.map((n) => notificationsApi.markAsRead(n.id)));
      // Always refetch from backend to ensure sync
      await loadNotifications(false, true);
    } catch (err: any) {
      console.error('Error marking all as read:', err);
      // Refetch on error to ensure we have correct state
      await loadNotifications(false, true);
      throw err;
    } finally {
      pendingOperationsRef.current.delete(operationKey);
    }
  }, [notifications, loadNotifications]);

  const markAsUnread = useCallback(async (id: number) => {
    // Prevent duplicate operations
    if (pendingOperationsRef.current.has(id)) {
      return;
    }
    
    pendingOperationsRef.current.add(id);
    
    try {
      await notificationsApi.markAsUnread(id);
      // Always refetch from backend to ensure sync
      await loadNotifications(false, true);
    } catch (err: any) {
      console.error('Error marking notification as unread:', err);
      // Refetch on error to ensure we have correct state
      await loadNotifications(false, true);
      throw err;
    } finally {
      pendingOperationsRef.current.delete(id);
    }
  }, [loadNotifications]);

  // Initial load and setup auto-refresh
  useEffect(() => {
    loadNotifications(true, false);
    
    // Auto-refresh every N seconds to keep in sync with backend
    const interval = setInterval(() => {
      loadNotifications(false, true);
    }, autoRefreshInterval);
    
    // Refresh when window gains focus (user comes back to tab)
    const handleFocus = () => {
      if (refreshOnFocus) {
        loadNotifications(false, true);
      }
    };
    
    if (refreshOnFocus) {
      window.addEventListener('focus', handleFocus);
    }
    
    // Cleanup
    return () => {
      clearInterval(interval);
      if (refreshOnFocus) {
        window.removeEventListener('focus', handleFocus);
      }
    };
  }, [caseId, autoRefreshInterval, refreshOnFocus]); // Only re-run if caseId changes

  const unreadCount = notifications.filter((n) => !n.read).length;

  return {
    notifications,
    loading,
    error,
    unreadCount,
    isRefreshing,
    refresh,
    markAsRead,
    markAllAsRead,
    markAsUnread,
  };
}

