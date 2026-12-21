-- Спринты проектов
CREATE TABLE sprints (
    sprint_id VARCHAR(16) PRIMARY KEY,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    CHECK (start_date <= end_date)
);

CREATE TABLE sprint_student_hours (
    sprint_id VARCHAR(16) NOT NULL REFERENCES sprints (sprint_id) ON DELETE CASCADE,
    project_id VARCHAR(8) NOT NULL REFERENCES projects (project_id) ON DELETE CASCADE,
    student_id INT NOT NULL REFERENCES users (user_id) ON DELETE CASCADE,
    week_number INT NOT NULL CHECK (week_number IN (1, 2)),
    hours_worked INT NOT NULL CHECK (hours_worked >= 0 AND hours_worked <= 40),
    PRIMARY KEY (sprint_id, project_id, student_id, week_number)
);

CREATE INDEX idx_sprint_student_hours_student ON sprint_student_hours (student_id);

CREATE TABLE student_score_balances (
    student_id INT PRIMARY KEY REFERENCES users (user_id) ON DELETE CASCADE,
    discipline_target INT NOT NULL DEFAULT 60 CHECK (discipline_target >= 0),
    current_discipline_score INT NOT NULL DEFAULT 0 CHECK (current_discipline_score >= 0),
    store_currency INT NOT NULL DEFAULT 0 CHECK (store_currency >= 0),
    CHECK (current_discipline_score <= discipline_target)
);

CREATE TABLE score_transactions (
    id VARCHAR(16) PRIMARY KEY,
    student_id INT NOT NULL REFERENCES student_score_balances (student_id) ON DELETE CASCADE,
    amount INT NOT NULL CHECK (amount >= 0),
    is_credit BOOLEAN NOT NULL, -- на будущее - true для начислений, false для списаний
    tx_type VARCHAR(50) NOT NULL CHECK (tx_type IN ('EarnedFromSprint', 'AdminAdjustment', 'StorePurchase')),

    -- Для EarnedFromSprint
    sprint_id VARCHAR(16) REFERENCES sprints (sprint_id) ON DELETE SET NULL,
    project_id VARCHAR(8) REFERENCES projects (project_id) ON DELETE SET NULL,
    week_number INT CHECK (week_number IN (1, 2)),

    -- Для AdminAdjustment
    admin_id INT REFERENCES users (user_id) ON DELETE SET NULL,
    reason VARCHAR(255),

    -- Для StorePurchase
    store_item_id VARCHAR(16),

    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),

    CHECK (
        (tx_type = 'EarnedFromSprint' AND sprint_id IS NOT NULL AND project_id IS NOT NULL AND week_number IS NOT NULL AND admin_id IS NULL AND reason IS NULL AND store_item_id IS NULL) OR
        (tx_type = 'AdminAdjustment' AND admin_id IS NOT NULL AND reason IS NOT NULL AND sprint_id IS NULL AND project_id IS NULL AND week_number IS NULL AND store_item_id IS NULL) OR
        (tx_type = 'StorePurchase' AND store_item_id IS NOT NULL AND sprint_id IS NULL AND project_id IS NULL AND week_number IS NULL AND admin_id IS NULL AND reason IS NULL)
    )
);

CREATE INDEX idx_score_transactions_student ON score_transactions (student_id);

