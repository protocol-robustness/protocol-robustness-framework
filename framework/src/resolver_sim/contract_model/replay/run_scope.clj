(ns resolver-sim.contract-model.replay.run-scope
  "Per-run isolation of application risk events, without loading the yield
   domain into the generic replay kernel.

   The yield engine accumulates short-circuit events in
   `resolver-sim.yield.risk-monitor`. The generic kernel needs two things from
   it: a fresh event scope around each run, so events never leak between runs,
   and the events of the current run for `:fail-on-short-circuits`. Both are
   resolved on demand:

   - If the risk monitor is not loaded, no application has produced risk events,
     so the scope is a no-op and the events are empty.
   - If the run declares forbidden short circuits, the monitor is loaded first,
     so the check can never pass merely because the domain was not yet loaded
     (fail closed).")

(def ^:private monitor-ns 'resolver-sim.yield.risk-monitor)

(defn- monitor-var [sym load?]
  (let [qualified (symbol (str monitor-ns) (name sym))]
    (if load?
      (requiring-resolve qualified)
      (when (find-ns monitor-ns) (resolve qualified)))))

(defn call-with-run-scope
  "Call `thunk` under a fresh risk-event scope. `forbidden` is the set of short
   circuits the run must not hit; when non-empty the risk monitor is loaded
   first so the scope is real."
  [forbidden thunk]
  (if-let [scoped (monitor-var 'call-with-fresh-risk-context (boolean (seq forbidden)))]
    (scoped thunk)
    (thunk)))

(defmacro with-run-scope [forbidden & body]
  `(call-with-run-scope ~forbidden (fn [] ~@body)))

(defn risk-events
  "Risk events accumulated in the current scope; [] when no risk monitor is
   loaded."
  []
  (if-let [events (monitor-var 'events false)]
    (events)
    []))
