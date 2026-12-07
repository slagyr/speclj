(ns speclj.dev.scittle-spec
  (:require [babashka.fs :as fs]
            [clojure.string :as str]
            [speclj.core :refer :all]
            [speclj.dev.scittle :as sut]))

(defn- scittle-srcs [html]
  (map second (re-seq #"type=\"application/x-scittle\" src=\"([^\"]+)\"" html)))

(describe "Scittle runner"

  (it "lists files that exist in speclj's sources"
    (doseq [file sut/load-order]
      (should (some #(fs/regular-file? (str % file)) sut/source-dirs))))

  (it "matches the load order in the README"
    (let [readme (slurp "README.md")
          srcs   (filter #(str/starts-with? % "speclj/") (scittle-srcs readme))]
      (should= sut/load-order srcs)))

  (it "builds a page that loads speclj, then the specs, then runs them"
    (let [page (sut/page ["spec/a_spec.cljc" "spec/b_spec.cljs"])
          srcs (scittle-srcs page)]
      (should= (concat (map #(str "/src/" %) sut/load-order) ["/spec/a_spec.cljc" "/spec/b_spec.cljs"]) srcs)
      (should (str/includes? page "(speclj.run.standard/arm)"))
      (should (< (str/index-of page "b_spec.cljs") (str/index-of page "run-specs")))))

  (context "serving"
    (with handler (sut/handler ["spec/scittle/speclj/scittle_spec.cljs"]))

    (it "serves the page"
      (should= 200 (:status (@handler {:uri "/"}))))

    (it "serves speclj's files from src/cljs and src/cljc"
      (should= (fs/file "src/cljs/speclj/platform.cljs") (:body (@handler {:uri "/src/speclj/platform.cljs"})))
      (should= (fs/file "src/cljc/speclj/core.cljc") (:body (@handler {:uri "/src/speclj/core.cljc"}))))

    (it "serves the listed specs"
      (should= 200 (:status (@handler {:uri "/spec/scittle/speclj/scittle_spec.cljs"}))))

    (it "serves nothing else"
      (should= 404 (:status (@handler {:uri "/spec/cljc/speclj/core_spec.cljc"})))
      (should= 404 (:status (@handler {:uri "/src/../deps.edn"})))
      (should= 404 (:status (@handler {:uri "/scittle/../../deps.edn"})))
      (should= 404 (:status (@handler {:uri "/deps.edn"}))))))
