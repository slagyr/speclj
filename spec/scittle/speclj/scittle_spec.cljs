(ns speclj.scittle-spec
  "Runs only in Scittle (bb spec-scittle).  Covers what Scittle does
  differently from compiled ClojureScript."
  (:require [speclj.components :as components]
            [speclj.config :as config]
            [speclj.core :refer [context describe it pending should should-contain should-have-invoked
                                 should-invoke should-not-have-invoked should-not-invoke should-throw should= should==
                                 stub with-stubs]]
            [speclj.report.documentation :as documentation]
            [speclj.report.silent :as silent]
            [speclj.results :as results]
            [speclj.run.standard :as standard]
            [speclj.running :as running]
            [speclj.stub]))

(defn greet [name] (str "Hello, " name))

(defn- run-inner
  "Runs `describe-fn` (which must define a describe) in a fresh runner and
   returns the results."
  [describe-fn]
  (let [runner    (standard/new-standard-runner)
        reporters [(silent/new-silent-reporter)]]
    (binding [config/*runner*    runner
              config/*reporters* reporters]
      (describe-fn)
      (running/run-and-report runner reporters))
    @(.-results runner)))

(defn- failure-message [f]
  (try (f) nil (catch :default e (ex-message e))))

(describe "speclj in Scittle"

  (context "running specs"

    (it "reports passes, failures and pendings"
      (let [results (run-inner #(describe "Inner"
                                  (it "passes" (should= 1 1))
                                  (it "fails" (should= 1 2))
                                  (it "throws" (throw (js/Error. "boom")))
                                  (it "pends" (pending "later"))))]
        (should= [true false false false] (map results/pass? results))
        (should= [false true true false] (map results/fail? results))
        (should= [false false false true] (map results/pending? results))
        (should= 2 (results/fail-count results))))

    (it "installs nested components given as lists and vectors"
      (let [results (run-inner #(describe "Inner"
                                  (list (it "one" (should true)))
                                  [(it "two" (should true)) (it "three" (should true))]
                                  (map identity [(it "four" (should true))])))]
        (should= 4 (count results))))

    (it "refuses nil components"
      (should-contain "you tried to add 'nil' to a spec"
                      (failure-message #(components/install nil (components/new-description "x" false "y")))))

    (it "names descriptions after their namespace"
      (binding [config/*runner* (standard/new-standard-runner)]
        (should= "speclj.scittle-spec" (.-ns (describe "Named"))))))

  (context "loading by name"

    (it "loads reporters"
      (should (instance? silent/SilentReporter (config/load-reporter "silent")))
      (should (instance? documentation/DocumentationReporter (config/load-reporter "documentation"))))

    (it "loads runners"
      (should-contain "StandardRunner" (pr-str (config/load-runner "standard"))))

    (it "says which reporter is missing"
      (should= "Failed to load reporter: nope" (failure-message #(config/load-reporter "nope")))))

  (context "unbound vars"

    (it "*parent-description* is nil outside a describe"
      (should= nil config/*parent-description*))

    (it "requires with-stubs before recording"
      (should-contain "Please add (with-stubs)" (failure-message #(speclj.stub/-record-invocation :x [])))))

  (context "should-throw"

    (it "catches what is thrown"
      (should-throw (throw (ex-info "boom" {})))
      (should-throw js/Error "boom" (throw (js/Error. "boom"))))

    (it "fails when nothing is thrown"
      (should-contain "Expected" (failure-message #(should-throw (+ 1 1))))))

  (context "maps"

    (it "compares maps by contents"
      (should== {:a 1 :b {:c 2}} {:b {:c 2} :a 1}))

    (it "shows what differs between maps"
      (let [message (failure-message #(should== {:a 1 :b 2} {:a 1 :b 3 :c 4}))]
        (should-contain "missing: {:b 2}" message)
        (should-contain "extra: {:b 3, :c 4}" message))))

  (context "stubs"
    (with-stubs)

    (it "record invocations"
      (let [f (stub :f {:return 42})]
        (should= 42 (f 1 2))
        (should-have-invoked :f {:with [1 2]})
        (should-not-have-invoked :g)))

    (it "should-invoke replaces a var"
      (should-invoke greet {:with ["Ann"] :return "Hi"}
        (should= "Hi" (greet "Ann"))))

    (it "should-not-invoke fails when the var is called"
      (should-contain "Expected: 0 invocations of greet"
                      (failure-message #(should-not-invoke greet {} (greet "Bob")))))

    ;; Scittle's clojure.core functions are not vars, so with-redefs (and
    ;; therefore should-invoke) can't replace them.  Stub your own functions.
    (it "can't replace clojure.core functions"
      (should-throw (should-invoke reverse {} (reverse [1]))))))
