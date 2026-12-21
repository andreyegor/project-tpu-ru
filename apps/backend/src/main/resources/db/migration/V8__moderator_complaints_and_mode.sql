ALTER TABLE projects ADD COLUMN moderator_comment varchar(1023);

-- Можно было просто куда-то поставить moderation_mode или флаг isKPP,
-- я решил что в будущем может понадобиться ещё разные настройки добавлять, которые можно будет переключать
CREATE TABLE system_settings (
    key VARCHAR(64) PRIMARY KEY,
    value VARCHAR(256) NOT NULL
);

INSERT INTO system_settings (key, value)
VALUES ('moderation_mode', 'KPP')
ON CONFLICT (key) DO NOTHING;

CREATE TABLE user_complaints (
    complaint_id VARCHAR(8) PRIMARY KEY,
    reporter_id INT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    target_user_id INT NOT NULL REFERENCES users(user_id) ON DELETE CASCADE,
    reason VARCHAR(1000) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'Pending',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    resolved_at TIMESTAMP WITH TIME ZONE,
    resolved_by INT REFERENCES users(user_id) ON DELETE SET NULL
);

CREATE INDEX idx_user_complaints_target_user_id ON user_complaints(target_user_id);
CREATE INDEX idx_user_complaints_status ON user_complaints(status);
