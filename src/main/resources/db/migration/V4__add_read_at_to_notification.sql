-- V4__add_read_at_to_notification.sql
-- Add read_at column to notification table to track when notifications are read

ALTER TABLE notification 
ADD COLUMN read_at TIMESTAMP NULL;

-- Create index for efficient querying of unread notifications
CREATE INDEX idx_notification_read_at 
ON notification(read_at);

-- Create composite index for efficient querying of user's unread notifications
CREATE INDEX idx_notification_user_read 
ON notification(user_id, read_at);

