(ns speclj.components)

(defprotocol SpecComponent
  (install [this description]))

#?(:scittle
   ;; Scittle can't name built-in types such as EmptyList, so test for them.
   (extend-protocol SpecComponent
     nil
     (install [_this _description] (throw (ex-info (str "Oops!  It looks like you tried to add 'nil' to a spec.  That's probably not what you wanted.") {})))
     default
     (install [this description]
       (when (or (seq? this) (vector? this))
         (doseq [component (seq this)] (install component description)))))

   :cljs
   (extend-protocol SpecComponent
     LazySeq
     (install [this description] (doseq [component (seq this)] (install component description)))
     List
     (install [this description] (doseq [component (seq this)] (install component description)))
     EmptyList
     (install [this description] (doseq [component (seq this)] (install component description)))
     PersistentVector
     (install [this description] (doseq [component (seq this)] (install component description)))
     nil
     (install [_this _description] (throw (ex-info (str "Oops!  It looks like you tried to add 'nil' to a spec.  That's probably not what you wanted.") {})))
     object
     (install [_this _description] (comment "Whatever...  Let them pass.")))

   :default
   (extend-protocol SpecComponent
     Object
     (install [_this _description] (comment "This prohibits multimethod defs, and other stuff.  Don't be so stingy! Let it pass."))
     nil
     (install [_this _description] (throw (Exception. (str "Oops!  It looks like you tried to add 'nil' to a spec.  That's probably not what you wanted."))))
     clojure.lang.Var
     (install [_this _description] (comment "Vars are cool.  Let them pass."))
     clojure.lang.Seqable
     (install [this description] (doseq [component (seq this)] (install component description)))))

(deftype Description [name is-focused? has-focus? ns parent children characteristics tags befores before-alls afters after-alls withs with-alls arounds around-alls loc]
  SpecComponent
  (install [this description]
    (reset! (.-parent this) description)
    (swap! (.-children description) conj this))
  Object
  (#?(:cljr ToString :default toString) [_this] (str "Description: " \" name \")))

(defn new-description
  ([name is-focused? ns] (new-description name is-focused? ns nil))
  ([name is-focused? ns loc]
   (Description. name (atom is-focused?) (atom false) ns (atom nil) (atom []) (atom []) (atom #{}) (atom []) (atom []) (atom []) (atom []) (atom []) (atom []) (atom []) (atom []) loc)))

(defn is-description? [component]
  (instance? Description component))

;; In Scittle an unbound var is truthy, so it gets an explicit nil.
#?(:scittle (def ^:dynamic *assertions* nil) :default (declare ^:dynamic *assertions*))
(defn inc-assertions! [] (swap! *assertions* inc))

(def ^:dynamic *source-loc* nil)

(deftype Characteristic [name parent body is-focused? loc]
  SpecComponent
  (install [this description]
    (reset! (.-parent this) description)
    (swap! (.-characteristics description) conj this))
  Object
  (#?(:cljr ToString :default toString) [_this] (str \" name \")))

(defn new-characteristic
  ([name body is-focused?] (new-characteristic name nil body is-focused? nil))
  ([name description body is-focused?] (new-characteristic name description body is-focused? nil))
  ([name description body is-focused? loc]
   (Characteristic. name (atom description) body (atom is-focused?) loc)))

(defn is-characteristic? [component]
  (instance? Characteristic component))

(deftype Before [body]
  SpecComponent
  (install [this description]
    (swap! (.-befores description) conj this)))

(defn new-before [body]
  (Before. body))

(deftype After [body]
  SpecComponent
  (install [this description]
    (swap! (.-afters description) conj this)))

(defn new-after [body]
  (After. body))

(deftype Around [body]
  SpecComponent
  (install [this description]
    (swap! (.-arounds description) conj this)))

(defn new-around [body]
  (Around. body))

(deftype BeforeAll [body]
  SpecComponent
  (install [this description]
    (swap! (.-before-alls description) conj this)))

(defn new-before-all [body]
  (BeforeAll. body))

(deftype AfterAll [body]
  SpecComponent
  (install [this description]
    (swap! (.-after-alls description) conj this)))

(defn new-after-all [body]
  (AfterAll. body))

(deftype AroundAll [body]
  SpecComponent
  (install [this description]
    (swap! (.-around-alls description) conj this)))

(defn new-around-all [body]
  (AroundAll. body))

(deftype With [name body set-var! value bang]
  SpecComponent
  (install [this description]
    (swap! (.-withs description) conj this))
  #?(:cljs cljs.core/IDeref :default clojure.lang.IDeref)
  (#?(:cljs -deref :default deref) [_this]
    (when (= ::none @value)
      (reset! value (body)))
    @value))

(defn reset-with [with]
  (reset! (.-value with) ::none)
  (when (.-bang with) (deref with)))

(defn new-with [name body set-var! bang]
  (let [with (With. name body set-var! (atom ::none) bang)]
    (when bang (deref with)) ; TODO - MDM: This is the wrong place to deref.  Should do it in body right after arounds.
    with))

(deftype WithAll [name body set-var! value bang]
  SpecComponent
  (install [this description]
    (swap! (.-with-alls description) conj this))
  #?(:cljs cljs.core/IDeref :default clojure.lang.IDeref)
  (#?(:cljs -deref :default deref) [_this]
    (when (= ::none @value)
      (reset! value (body)))
    @value))

(defn new-with-all [name body set-var! bang]
  (let [with-all (WithAll. name body set-var! (atom ::none) bang)]
    (when bang (deref with-all))
    with-all))

(deftype Tag [name]
  SpecComponent
  (install [_this description]
    (swap! (.-tags description) conj name)))

(defn new-tag [name]
  (Tag. name))
