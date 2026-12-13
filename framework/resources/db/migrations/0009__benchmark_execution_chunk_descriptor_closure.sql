-- Bind the complete worker authorization descriptor to the existing durable
-- fixed-chunk registration. Legacy registrations remain readable as an
-- all-null descriptor; new checkpoint-aware callers register all fields.

ALTER TABLE benchmark_execution_chunk
    ADD COLUMN expected_sensitivity_root TEXT,
    ADD COLUMN expected_executable_distribution_root TEXT,
    ADD COLUMN expected_execution_ids_edn TEXT;

ALTER TABLE benchmark_execution_chunk
    ADD CONSTRAINT benchmark_execution_chunk_descriptor_closure
    CHECK (
      (expected_sensitivity_root IS NULL
       AND expected_executable_distribution_root IS NULL
       AND expected_execution_ids_edn IS NULL)
      OR
      (expected_sensitivity_root IS NOT NULL
       AND btrim(expected_sensitivity_root) <> ''
       AND expected_executable_distribution_root IS NOT NULL
       AND btrim(expected_executable_distribution_root) <> ''
       AND expected_execution_ids_edn IS NOT NULL
       AND btrim(expected_execution_ids_edn) <> '')
    );

CREATE OR REPLACE FUNCTION benchmark_execution_guard_run_transition()
RETURNS trigger AS $$
BEGIN
    IF OLD.registration_complete
       AND (OLD.run_plan_root <> NEW.run_plan_root
            OR OLD.execution_plan_root <> NEW.execution_plan_root
            OR OLD.chunk_set_root IS DISTINCT FROM NEW.chunk_set_root
            OR OLD.expected_chunk_count IS DISTINCT FROM NEW.expected_chunk_count) THEN
        RAISE EXCEPTION 'benchmark execution registration identity is immutable'
          USING ERRCODE = '23514';
    END IF;

    IF OLD.registration_complete AND NOT NEW.registration_complete THEN
        RAISE EXCEPTION 'benchmark execution registration cannot be reopened'
          USING ERRCODE = '23514';
    END IF;

    IF NOT OLD.registration_complete AND NEW.registration_complete
       AND (NEW.chunk_set_root IS NULL OR NEW.expected_chunk_count IS NULL
            OR (SELECT count(*) FROM benchmark_execution_chunk WHERE run_id = OLD.run_id)
               <> NEW.expected_chunk_count
            OR EXISTS (SELECT 1 FROM benchmark_execution_chunk
                       WHERE run_id = OLD.run_id AND expected_input_root IS NULL)) THEN
        RAISE EXCEPTION 'benchmark execution registration is incomplete'
          USING ERRCODE = '23514';
    END IF;

    IF OLD.coordination_status IN ('execution-complete', 'failed')
       AND NEW.coordination_status <> OLD.coordination_status THEN
        RAISE EXCEPTION 'benchmark execution run is terminal: %', OLD.coordination_status
          USING ERRCODE = '23514';
    END IF;

    IF OLD.coordination_status = 'dispatching'
       AND NEW.coordination_status NOT IN ('dispatching', 'execution-complete', 'failed') THEN
        RAISE EXCEPTION 'invalid benchmark execution run transition: % -> %',
          OLD.coordination_status, NEW.coordination_status
          USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION benchmark_execution_guard_chunk_registration()
RETURNS trigger AS $$
DECLARE
    complete BOOLEAN;
    guarded_run_id TEXT;
BEGIN
    guarded_run_id := CASE WHEN TG_OP = 'DELETE' THEN OLD.run_id ELSE NEW.run_id END;
    SELECT registration_complete INTO complete
      FROM benchmark_execution_run
     WHERE run_id = guarded_run_id
     FOR KEY SHARE;

    IF TG_OP = 'UPDATE'
       AND complete
       AND (OLD.run_id <> NEW.run_id
            OR OLD.chunk_id <> NEW.chunk_id
            OR OLD.expected_input_root IS DISTINCT FROM NEW.expected_input_root
            OR OLD.expected_work_root <> NEW.expected_work_root
            OR OLD.expected_sensitivity_root IS DISTINCT FROM NEW.expected_sensitivity_root
            OR OLD.expected_executable_distribution_root IS DISTINCT FROM NEW.expected_executable_distribution_root
            OR OLD.expected_execution_ids_edn IS DISTINCT FROM NEW.expected_execution_ids_edn) THEN
        RAISE EXCEPTION 'benchmark execution chunk descriptor is immutable after registration'
          USING ERRCODE = '23514';
    END IF;

    IF TG_OP = 'INSERT' AND complete THEN
        RAISE EXCEPTION 'benchmark execution chunk set is immutable after registration'
          USING ERRCODE = '23514';
    END IF;

    IF TG_OP = 'DELETE' AND complete AND pg_trigger_depth() = 1 THEN
        RAISE EXCEPTION 'benchmark execution chunk set is immutable after registration'
          USING ERRCODE = '23514';
    END IF;

    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END;
$$ LANGUAGE plpgsql;
