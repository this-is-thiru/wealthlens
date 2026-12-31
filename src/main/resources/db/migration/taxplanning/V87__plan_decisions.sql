-- W-944, W-945: what the person decided about a plan's steps, and the plan they follow with everything it was worked out from. Both are only a
-- draft's, and are deleted with it.
CREATE TABLE tax.tax_plan_decisions (
    id           VARCHAR(255) PRIMARY KEY,
    draft_id     TEXT         NOT NULL,
    step_kind    TEXT         NOT NULL,
    step_code    TEXT         NOT NULL,
    decision     TEXT         NOT NULL,
    decided_at   TIMESTAMP(6) NOT NULL,
    created_by   TEXT,
    updated_by   TEXT,
    created_at   TIMESTAMP(6),
    updated_at   TIMESTAMP(6)
);
CREATE UNIQUE INDEX tax_plan_decisions_step_idx ON tax.tax_plan_decisions (draft_id, step_kind, step_code);

CREATE TABLE tax.tax_followed_plans (
    id           VARCHAR(255) PRIMARY KEY,
    draft_id     TEXT         NOT NULL,
    revision     INT          NOT NULL DEFAULT 0,
    kept_at      TIMESTAMP(6) NOT NULL,
    plan_json    TEXT         NOT NULL,
    inputs_json  TEXT         NOT NULL,
    created_by   TEXT,
    updated_by   TEXT,
    created_at   TIMESTAMP(6),
    updated_at   TIMESTAMP(6)
);
CREATE UNIQUE INDEX tax_followed_plans_draft_idx ON tax.tax_followed_plans (draft_id);
