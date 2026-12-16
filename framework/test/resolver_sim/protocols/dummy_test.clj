(ns resolver-sim.protocols.dummy-test
  (:require [clojure.test :refer [deftest is]]
            [resolver-sim.protocols.dummy :as dummy]
            [resolver-sim.protocols.protocol :as proto]))

(deftest dummy-implements-every-simulation-adapter-method
  (let [adapter dummy/protocol
        world {:x 1}]
    (is (= "dummy" (proto/protocol-id adapter)))
    (is (= {:ok true :event {:a 1} :error nil}
           (proto/resolve-id-alias adapter {:a 1} {})))
    (is (nil? (proto/created-id adapter {:action "noop"} {})))
    (is (= {:ok false :error :unsupported-projection}
           (proto/project-state adapter world {:query :anything})))
    (is (= {:ok? true :violations nil}
           (proto/check-invariants-single adapter world)))
    (is (= {:ok true :world world}
           (proto/dispatch-action adapter {} world {:action "noop"})))))
