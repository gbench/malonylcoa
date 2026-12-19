package gbench.util.data.erdl;

import java.util.*;
import java.util.function.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.*;
import java.util.stream.Stream;

/**
 * ERDLEngine —— ERDL（ER Definition & Retrieval Language）的参考实现引擎。
 *
 * <p>
 * ERDL 是一门把「数据建模」与「数据检索」统一到同一份 IR 之上的微型语言。 三前端（defkeys / protofks / 库自省）→ 一
 * IR（erdinfo）→ 多后端（queryplan / DDL）。
 *
 * <p>
 * 本类为纯 Java 实现，无第三方依赖，可在任意 JDK 11+ 编译运行。 它从 HrTest.ErDslHelper
 * 的设计抽出并补齐了白皮书中标为「未实现」的枢纽： protofks2defkeys（归一化）与 defkeys2ddl（建模后端）。
 *
 * <p>
 * 设计要点（见 ERDL 白皮书）：
 * <ul>
 * <li>约定优于配置：外键靠 {@code _id}，表名靠 {@code t_} 前缀，主键隐含 {@code id}，类型默认
 * varchar(256)</li>
 * <li>事实/方向分离：{@link FkEdge}（无向事实）与 {@link EdgeNode}（有向遍历）分开</li>
 * <li>约束传播：{@code +} 沿链条传递，{@code _} 为阻断闸门</li>
 * </ul>
 *
 * <p>
 * 说明：与 HrTest 不同，本引擎不依赖数据库。erdinfo 的 {@code data}（样本 DFrame）以
 * {@code List<Map<String,Object>>} 形式可选承载；检索后端直接产出 SQL 字符串（可交给任意 JDBC 执行）。
 */
public final class ERDLEngine {

	// ============================ 领域原语（IR 类型） ============================

	/** 检索查询：startEntity(startColumn) -> endEntity [?multi] */
	public static final class Query {
		public final String startEntity, startColumn, endEntity;
		public final boolean multi;

		public Query(String s, String col, String e, boolean m) {
			this.startEntity = s;
			this.startColumn = col;
			this.endEntity = e;
			this.multi = m;
		}

		public String toString() {
			return startEntity + (startColumn != null ? "(" + startColumn + ")" : "") + "->" + endEntity
					+ (multi ? "?" : "");
		}
	}

	/** 外键边：无向物理事实 childTable.fkColumn -> parentTable.pkColumn */
	public static final class FkEdge {
		private final String childTable, fkColumn, parentTable, pkColumn;
		private final boolean notNull; // + 强约束（NOT NULL）

		public FkEdge(String c, String fk, String p, String pk, boolean nn) {
			this.childTable = c;
			this.fkColumn = fk;
			this.parentTable = p;
			this.pkColumn = pk;
			this.notNull = nn;
		}

		public String pt() {
			return this.parentTable;
		}

		public String ct() {
			return this.childTable;
		}

		public String pk() {
			return this.pkColumn;
		}

		public String fk() {
			return this.fkColumn;
		}

		public boolean isChildToParent(String from) {
			return childTable.equals(from);
		}

		public String other(String cur) {
			return cur.equals(childTable) ? parentTable : childTable;
		}

		/**
		 * 
		 * @param flag 是否采用从parent->child次序, true:parent->child;false:child->parent
		 * @return
		 */
		public String toString(final boolean flag) {
			final var nn = (notNull ? " [NN]" : "");
			return flag ? "%s:%s->%s:%s".formatted(parentTable, pkColumn, childTable, fkColumn, nn)
					: "%s:%s->%s:%s".formatted(childTable, fkColumn, parentTable, pkColumn, nn);
		}

		public String toString() {
			return toString(false);
		}
	}

	/** 边节点：有向遍历语义。to = 进入方式（非目标节点）。 */
	private static final class EdgeNode {
		final String to;
		final FkEdge edge;

		EdgeNode(String t, FkEdge e) {
			this.to = t;
			this.edge = e;
		}
	}

	/** 表元数据：IR 中每张表的条目。keys 保序去重；notNullKeys 记录非空列；data 为可选样本。 */
	public static final class TableMeta {
		public final String name;
		public final LinkedHashSet<String> keys = new LinkedHashSet<>();
		public final Set<String> notNullKeys = new HashSet<>();
		public final Map<String, String> explicitType = new LinkedHashMap<>(); // key^type / key^{type} / key:type
		public List<Map<String, Object>> data = null;

		public TableMeta(String name) {
			this.name = name;
		}

		public TableMeta addKey(String k) {
			keys.add(k);
			return this;
		}

		public TableMeta addKeys(Collection<String> ks) {
			keys.addAll(ks);
			return this;
		}

		public TableMeta addTypedKey(String k, String type) {
			addKey(k);
			if (type != null)
				explicitType.put(k, type);
			return this;
		}

		public String toString() {
			return name + keys;
		}
	}

	/** IR：erdinfo —— LinkedHashMap&lt;表名, TableMeta&gt;，保序。 */
	public static final class ErdInfo extends LinkedHashMap<String, TableMeta> {
		private static final long serialVersionUID = -1298590964354446287L;

		public ErdInfo() {
			super();
		}

		public static ErdInfo of() {
			return new ErdInfo();
		}

		public TableMeta table(String t) {
			return computeIfAbsent(t, TableMeta::new);
		}
	}

	// ============================ 命名约定 ============================

	private static final String DEFAULT_TYPE = "varchar(256)";

	public static String tableName(String entity) {
		return entity.startsWith("t_") ? entity : "t_" + entity;
	}

	public static String alias(String table) {
		return table.replaceFirst("^t_", "");
	}

	public static String quote(String id) {
		return "`" + id.replace("`", "``") + "`";
	}

	// ============================ 前端 1：defkeys 解析 ============================

	private static final Pattern DEFKEYS = Pattern.compile("\\s*([-_a-zA-Z0-9]+)\\s*(\\(\\s*(.*)\\s*\\))?\\s*",
			Pattern.DOTALL);

	/**
	 * 解析 defkeys 文本为 erdinfo（IR）。 形态：{@code t_user(id,name^{varchar(100)});
	 * t_role(id,name); ...} 支持 key^type、key^{type}、key:type 三种等价的显式类型写法
	 * （大括号只是装饰，类型原样采用；类型存入 explicitType，DDL 优先采用）。
	 */
	public ErdInfo parseDefkeys(String erdesc) {
		final ErdInfo ir = ErdInfo.of();
		if (erdesc == null)
			return ir; // null → 交由库自省（未实现，返回空）
		for (String line : erdesc.split("[\\n;]+")) {
			final Matcher m = DEFKEYS.matcher(line);
			if (!m.matches())
				continue;
			final String table = tableName(m.group(1));
			final TableMeta meta = ir.table(table);
			final String rawKeys = m.group(3);
			if (rawKeys != null && !rawKeys.isEmpty()) {
				for (KeyDef kd : parseKeyDefs(rawKeys))
					meta.addTypedKey(kd.name, kd.type);
			}
		}
		return ir;
	}

	// ============================ 前端 2：protofks 解析 + 归一化
	// ============================

	/** 名称词法：表名/实体名允许字母、数字、下划线与连字符。 */
	private static final Pattern NAME = Pattern.compile("[-_a-zA-Z0-9]+");
	// 实体名不含尾部下划线；修饰符 + / _ / +_ / _+ 单独捕获。名字允许内部下划线（如 user_role）。
	private static final Pattern REF = Pattern.compile("([-_a-zA-Z0-9]*[a-zA-Z0-9])(\\+_?|_\\+)?");

	/** 键定义：字段名 + 可选显式类型（来自 key^type / key^{type} / key:type，三者等价）。 */
	static final class KeyDef {
		final String name, type;

		KeyDef(String n, String t) {
			name = n;
			type = t;
		}
	}

	/** 语句形态：$entity/#entity 通配、child->[parents] 关系、name(keys) 私有字段、a,b,c 极简链。 */
	private static final class StmtClass {
		final String kind; // "$" | "#" | "rel" | "keys" | "chain"
		final String name; // rel：child 表；keys：表名
		final String body; // rel：引用列表；keys/$/#：键列表

		StmtClass(String k, String n, String b) {
			kind = k;
			name = n;
			body = b;
		}
	}

	/** 返回 s 中下标 open 处的开括号所对应的闭括号下标；未闭合返回 -1（支持嵌套）。 */
	private static int matching(String s, int open, char o, char c) {
		int depth = 0;
		for (int i = open; i < s.length(); i++) {
			final char ch = s.charAt(i);
			if (ch == o)
				depth++;
			else if (ch == c) {
				depth--;
				if (depth == 0)
					return i;
			}
		}
		return -1;
	}

	/**
	 * 语句分类。取代原先 {@code [^)]*} 形式的正则——那些正则在 {@code name^varchar(64)}、
	 * {@code amount^{decimal(30,5)}} 这类含嵌套小括号的键上会提前截断， 使整条语句被静默丢弃。 本方法按括号配对读取，嵌套括号与
	 * {@code ^{...}} 里的逗号都能正确处理。
	 */
	private static StmtClass classify(String raw) {
		final String s = raw.trim();
		if (s.isEmpty())
			return null;
		if (s.startsWith("$entity") || s.startsWith("#entity")) {
			final int p = s.indexOf('(');
			if (p < 0)
				return null;
			final int q = matching(s, p, '(', ')');
			final String body = q > p ? s.substring(p + 1, q) : s.substring(p + 1);
			return new StmtClass(s.charAt(0) == '$' ? "$" : "#", null, body);
		}
		final int arrow = s.indexOf("->");
		if (arrow >= 0) {
			final String child = s.substring(0, arrow).trim();
			if (!NAME.matcher(child).matches())
				return null;
			String rest = s.substring(arrow + 2).trim();
			if (rest.startsWith("[")) {
				final int close = matching(rest, 0, '[', ']');
				rest = close > 0 ? rest.substring(1, close) : rest.substring(1);
			}
			if (rest.isBlank())
				return null; // user-> 空引用：判为落空，不产出半张表
			return new StmtClass("rel", child, rest);
		}
		final int p = s.indexOf('(');
		if (p > 0) {
			final String name = s.substring(0, p).trim();
			if (!NAME.matcher(name).matches())
				return null;
			final int q = matching(s, p, '(', ')');
			if (q < 0)
				return null;
			return new StmtClass("keys", name, s.substring(p + 1, q));
		}
		return new StmtClass("chain", null, s);
	}

	/** 归一化：protofks → defkeys（IR）。实现白皮书 §12 的三步展开 + §6 的 +/_ 传播状态机。 */
	public ErdInfo protofks2defkeys(String proto) {
		final ErdInfo ir = ErdInfo.of();
		if (proto == null || proto.isBlank())
			return ir;

		final List<KeyDef> commonKeys = new ArrayList<>(); // $entity：铺给所有表（含关系表）
		final List<KeyDef> entityKeys = new ArrayList<>(); // #entity：只铺给实体表（非关系表）
		final LinkedHashSet<String> entitySet = new LinkedHashSet<>(); // 保序，保证输出可复现
		final LinkedHashSet<String> relationSet = new LinkedHashSet<>(); // 关系表：C2Ps 中 parent 数 > 1 的 child
		final List<StmtClass> stmts = new ArrayList<>();

		// 预扫描：收集实体名、$entity/#entity 公共字段，以及关系表判定所需的 C2Ps 结构。
		// 关系表判定（从 erdesc 整体看）：C->[P1,P2,...] 中 P 数 > 1 时 C 为关系表；
		// 只要 C 在任一条 C2Ps 里满足该条件，C 在整个 erdesc 中即为关系表，否则为实体表。
		for (String raw : proto.split("[;\\n]+")) {
			final StmtClass c = classify(raw);
			if (c == null)
				continue;
			stmts.add(c);
			switch (c.kind) {
			case "$":
				commonKeys.addAll(parseKeyDefs(c.body));
				break;
			case "#":
				entityKeys.addAll(parseKeyDefs(c.body));
				break;
			case "keys":
				entitySet.add(tableName(c.name));
				break;
			case "rel": {
				final String child = tableName(c.name);
				entitySet.add(child);
				final List<Ref> refs = parseRefs(c.body);
				for (Ref r : refs)
					entitySet.add(tableName(r.name));
				if (refs.size() > 1) // parent 数 > 1 → child 是关系表
					relationSet.add(child);
				break;
			}
			default: { // 极简链：相邻对合成关系表
				final List<Ref> refs = parseRefs(c.body);
				for (int i = 0; i + 1 < refs.size(); i++) {
					final String a = refs.get(i).name, b = refs.get(i + 1).name;
					entitySet.add(tableName(a));
					entitySet.add(tableName(b));
					relationSet.add(tableName(a + "_" + b));
				}
				break;
			}
			}
		}

		// ① $entity 通配：给每张表（含关系表）铺公共字段（带类型）。
		// 关键：极简链（如 user+,role+,permission+）合成的 t_user_role / t_role_permission
		// 只登记在 relationSet 中，并不在 entitySet 里——若只遍历 entitySet，关系表就被漏掉，
		// $entity 便不是「对所有表有效」。故此处取 entitySet ∪ relationSet 的全集。
		final LinkedHashSet<String> allTables = new LinkedHashSet<>(entitySet);
		allTables.addAll(relationSet);
		for (String t : allTables)
			applyKeys(ir.table(t), commonKeys);
		// ①' #entity 通配：只给实体表（非关系表）铺字段
		for (String t : allTables)
			if (!relationSet.contains(t))
				applyKeys(ir.table(t), entityKeys);

		// 逐语句处理
		for (StmtClass c : stmts) {
			switch (c.kind) {
			case "$":
			case "#":
				break; // 已在 ①/①' 处理
			case "rel": {
				// 关系形态：child->[a+,b]（中括号）与 child->a[,b]（裸引用，中括号可省）
				final String child = tableName(c.name);
				ir.table(child).addKey("id");
				applyPropagation(ir, child, parseRefs(c.body));
				break;
			}
			case "keys": {
				// 私有字段：user(account,pw) / entry(drcr^integer,amount^{decimal(30,5)})
				applyKeys(ir.table(tableName(c.name)), parseKeyDefs(c.body));
				break;
			}
			default: { // 极简链：user+,role_+,permission
				final List<Ref> refs = parseRefs(c.body);
				if (refs.size() > 1)
					applyChainAsRelations(ir, refs);
				break;
			}
			}
		}
		return ir;
	}

	/** 引用修饰：+ 两侧皆强并向后传递；_ 为闸门；+_ 先强后弱；_+ 先弱后强。 */
	private static final class Ref {
		final String name;
		final boolean strong; // 兼容括号形态：[a+,b] 中 + 为真
		final boolean gate; // 兼容括号形态：_ 为阻断闸门
		final boolean toLeft; // 与左邻实体（链中前一个）的关联是否强（NOT NULL）
		final boolean toRight; // 与右邻实体（链中后一个）的关联是否强（NOT NULL）
		final boolean propagate; // 是否把强关联向后（下一个位置）传递
		final boolean explicit; // 是否显式带修饰符；未显式者才继承传递位

		Ref(String n, boolean s, boolean g, boolean l, boolean r, boolean p, boolean e) {
			name = n;
			strong = s;
			gate = g;
			toLeft = l;
			toRight = r;
			propagate = p;
			explicit = e;
		}
	}

	private static List<Ref> parseRefs(String list) {
		final List<Ref> out = new ArrayList<>();
		for (String r : splitTop(list)) {
			final Matcher rm = REF.matcher(r.trim());
			if (!rm.matches() || rm.group(1) == null)
				continue;
			final String name = rm.group(1);
			final String mod = rm.group(2) == null ? "" : rm.group(2);
			// 首符管左邻、次符管右邻；单 + 两侧皆强且向后传递；_ 仅作闸门。
			final boolean strong = mod.contains("+");
			final boolean gate = mod.contains("_");
			final boolean toLeft = mod.startsWith("+");
			final boolean toRight = mod.endsWith("+");
			final boolean propagate = mod.equals("+");
			final boolean explicit = !mod.isEmpty();
			out.add(new Ref(name, strong, gate, toLeft, toRight, propagate, explicit));
		}
		return out;
	}

	/** 完整形态：child->[refs]。+ 传播 / _ 闸门决定每个外键列 NOT NULL。 */
	private void applyPropagation(ErdInfo ir, String child, List<Ref> refs) {
		boolean propagate = false;
		final TableMeta cm = ir.table(child);
		for (Ref r : refs) {
			final String parent = tableName(r.name);
			ir.table(parent).addKey("id"); // 父表结构性主键：REFERENCES 有目标列，且不生成空表
			final boolean nn = r.strong || propagate;
			cm.addKey(r.name + "_id");
			if (nn)
				cm.notNullKeys.add(r.name + "_id");
			// 传播位更新：+（非 +_）置位；_ 清位
			if (r.strong && !r.gate)
				propagate = true;
			if (r.gate)
				propagate = false;
		}
	}

	/**
	 * 极简链形态（白皮书 §6 第 4 级）：把相邻对 (a,b),(b,c)... 视为关系， 生成关系表 t_{a}_{b}(id,a_id,b_id)，按
	 * + 传播/_ 闸门决定可空性。 这是「user+,role_+,permission」在无法显式给出 child 时的合理解释。
	 */
	private void applyChainAsRelations(ErdInfo ir, List<Ref> refs) {
		boolean propagate = false; // 由前一位显式 + 传来的强关联继承位
		for (int i = 0; i + 1 < refs.size(); i++) {
			final Ref a = refs.get(i), b = refs.get(i + 1);
			final String rel = tableName(a.name + "_" + b.name);
			final TableMeta rm = ir.table(rel);
			rm.addKey("id");
			// a 侧：a 与右邻 b 的关联。显式修饰看自身右侧；未显式者继承传递位。
			final boolean nnA = a.explicit ? a.toRight : propagate;
			rm.addKey(a.name + "_id");
			if (nnA)
				rm.notNullKeys.add(a.name + "_id");
			// b 侧：b 与左邻 a 的关联。显式修饰看自身左侧；未显式者继承 a 的传递位。
			final boolean nnB = b.explicit ? b.toLeft : a.propagate;
			rm.addKey(b.name + "_id");
			if (nnB)
				rm.notNullKeys.add(b.name + "_id");
			// 链中实体表的结构性主键：即使整条 erdesc 不带 $entity，也不产出「零列」空表
			ir.table(tableName(a.name)).addKey("id");
			ir.table(tableName(b.name)).addKey("id");
			propagate = a.propagate;
		}
	}

	/**
	 * 解析单个键词法：{@code name}、{@code name^type}、{@code name^{type}}、{@code name:type}
	 * 四者等价。 大括号只是装饰（白皮书记述「{type} 没有意义」），一律剥离；类型原样采用，不做归一化。
	 */
	static KeyDef parseKeyDef(String raw) {
		final String s = raw.trim();
		if (s.isEmpty())
			return null;
		int sep = -1;
		for (int i = 0; i < s.length(); i++) {
			final char ch = s.charAt(i);
			if (ch == '^' || ch == ':') {
				sep = i;
				break;
			}
		}
		if (sep < 0)
			return new KeyDef(s, null);
		final String name = s.substring(0, sep).trim();
		String type = s.substring(sep + 1).trim();
		if (type.startsWith("{"))
			type = type.substring(1);
		if (type.endsWith("}"))
			type = type.substring(0, type.length() - 1);
		type = type.trim();
		if (name.isEmpty())
			return null;
		return new KeyDef(name, type.isEmpty() ? null : type);
	}

	/** 解析键列表：顶层逗号切分（见 {@link #splitTop}），括号内的逗号不切（如 decimal(30,5)）。 */
	static List<KeyDef> parseKeyDefs(String raw) {
		final List<KeyDef> out = new ArrayList<>();
		if (raw == null)
			return out;
		for (String k : splitTop(raw)) {
			final KeyDef kd = parseKeyDef(k);
			if (kd != null)
				out.add(kd);
		}
		return out;
	}

	/** 把一批键定义（含显式类型）装进表元数据。 */
	private static void applyKeys(TableMeta t, List<KeyDef> keys) {
		for (KeyDef k : keys)
			t.addTypedKey(k.name, k.type);
	}

	/** 按顶层逗号切分，忽略 ^{...} / (...) 内的逗号（如 decimal(19,4)）。 */
	static List<String> splitTop(String s) {
		final List<String> out = new ArrayList<>();
		final StringBuilder buf = new StringBuilder();
		int depth = 0;
		for (int i = 0; i < s.length(); i++) {
			final char ch = s.charAt(i);
			if (ch == '(')
				depth++;
			else if (ch == ')')
				depth--;
			if (ch == ',' && depth == 0) {
				final String t = buf.toString().trim();
				if (!t.isEmpty())
					out.add(t);
				buf.setLength(0);
			} else
				buf.append(ch);
		}
		final String t = buf.toString().trim();
		if (!t.isEmpty())
			out.add(t);
		return out;
	}

	// ============================ 图构建 + BFS ============================

	/** 从 IR 收集 表→列集合。 */
	public Map<String, Set<String>> collectColumns(ErdInfo ir) {
		final Map<String, Set<String>> res = new LinkedHashMap<>();
		for (TableMeta m : ir.values())
			res.put(m.name, new LinkedHashSet<>(m.keys));
		return res;
	}

	/** 依据 xxx_id 命名约定推导外键边（无向事实）。 */
	public List<FkEdge> inferEdges(ErdInfo ir) {
		final Map<String, Set<String>> cols = collectColumns(ir);
		final List<FkEdge> edges = new ArrayList<>();
		for (Map.Entry<String, Set<String>> en : cols.entrySet()) {
			final String child = en.getKey();
			for (String col : en.getValue()) {
				if (!col.endsWith("_id"))
					continue;
				final String ref = col.substring(0, col.length() - "_id".length());
				final String parent = tableName(ref);
				if (cols.containsKey(parent)) {
					final boolean nn = ir.get(child).notNullKeys.contains(col);
					edges.add(new FkEdge(child, col, parent, "id", nn));
				}
			}
		}
		return edges;
	}

	/** 无向无权图 BFS 最短路。返回边序列（start→target），找不到返回 null。 */
	public List<FkEdge> findPath(String start, String target, List<FkEdge> edges) {
		final String s = tableName(start), t = tableName(target);
		final Map<String, List<EdgeNode>> graph = new HashMap<>();
		for (FkEdge e : edges) {
			graph.computeIfAbsent(e.childTable, k -> new ArrayList<>()).add(new EdgeNode(e.parentTable, e));
			graph.computeIfAbsent(e.parentTable, k -> new ArrayList<>()).add(new EdgeNode(e.childTable, e));
		}
		final ArrayDeque<String> q = new ArrayDeque<>();
		final Map<String, FkEdge> parentEdge = new HashMap<>();
		final Set<String> visited = new HashSet<>();
		q.add(s);
		visited.add(s);
		while (!q.isEmpty()) {
			final String cur = q.poll();
			if (cur.equals(t)) {
				final List<FkEdge> path = new ArrayList<>();
				String node = t;
				while (!node.equals(s)) {
					final FkEdge e = parentEdge.get(node);
					if (e == null)
						return null;
					path.add(e);
					node = e.other(node);
				}
				Collections.reverse(path);
				return path;
			}
			for (EdgeNode n : graph.getOrDefault(cur, List.of())) {
				if (visited.add(n.to)) {
					parentEdge.put(n.to, n.edge);
					q.add(n.to);
				}
			}
		}
		return null;
	}

	// ============================ 检索 DSL 解析 ============================

	private static final Pattern QUERY = Pattern.compile(
			"\\s*([-_a-zA-Z0-9]+)\\s*(?:\\(\\s*([-_a-zA-Z0-9]+)\\s*\\))?\\s*->\\s*([-_a-zA-Z0-9]+)\\s*(\\?)?\\s*");

	public Query parseQuery(String dsl) {
		final Matcher m = QUERY.matcher(dsl);
		if (!m.matches())
			throw new IllegalArgumentException("非法查询 DSL: " + dsl);
		return new Query(tableName(m.group(1)), m.group(2), tableName(m.group(3)), m.group(4) != null);
	}

	// ============================ 后端 1：SQL 生成 ============================

	/**
	 * 别名后缀生成器：局部唯一即可（每步 2 个号）。
	 * <p>
	 * 注意：必须用 floorMod 压到非负区间。原始的 {@code n*31+0x9E3779B9} 在 n 较小时即为负数 （0x9E3779B9 作为
	 * int 是负值），Integer.toString(x,36) 会产出带 '-' 的后缀， 生成形如 {@code user_role_-r4qa87}
	 * 的非法标识符，H2/MySQL 等会直接报语法错误。
	 */
	static String hashstr(int n) {
		return Integer.toString(Math.floorMod(n * 31 + 0x9E3779B9, 1 << 30), 36);
	}

	/**
	 * 依据查询与路径生成 SQL。 别名策略（白皮书 §9）：起点用表名（无别名）；JOIN 步别名局部唯一（hashstr 后缀）；终点取当前别名。
	 *
	 * @param filterValue 过滤值；为整数/数值直接拼，为字符串则加引号并转义（生产应改参数化）
	 */
	public String buildSql(Query q, List<FkEdge> path, Object filterValue) {
		final String startTable = tableName(q.startEntity);
		final String endTable = tableName(q.endEntity);
		final AtomicInteger ai = new AtomicInteger(0);

		// 别名账本：表 -> 本次生成中该表实际使用的限定名。
		// 关键：SELECT 列表 / ON 子句 / WHERE 全部查这本账，保证「分配」与「使用」一致。
		// 起点表不进账（白皮书 §9：起点用表名、不设别名），限定名即表名本身。
		final Map<String, String> aliasOf = new HashMap<>();
		// 起点表 → 表名（无别名）
		aliasOf.put(startTable, startTable);

		// 为 JOIN 中出现的一张表分配（或复用）限定名：起点用表名，其余分配带 hash 后缀的局部别名
		final java.util.function.Function<String, String> ref = t -> {
			if (t.equals(startTable))
				return startTable;
			return aliasOf.computeIfAbsent(t, k -> alias(k) + "_" + hashstr(ai.getAndIncrement()));
		};

		// 先按路径顺序把终点表也登记进账本（终点可能在 JOIN 中段出现，SELECT 要引用它）
		// 注意：只在路径非空时才需要；路径为空时终点==起点，直接用表名
		for (FkEdge edge : path) {
			ref.apply(tableName(edge.childTable));
			ref.apply(tableName(edge.parentTable));
		}
		final String endAlias = ref.apply(endTable);

		final StringBuilder sql = new StringBuilder();
		sql.append("SELECT ").append(q.multi ? "DISTINCT " : "").append(quote(endAlias)).append(".* ").append("FROM ")
				.append(quote(startTable));

		String currentTable = startTable;
		for (FkEdge edge : path) {
			final String childTable = tableName(edge.childTable);
			final String parentTable = tableName(edge.parentTable);
			final String childAlias = ref.apply(childTable);
			final String parentAlias = ref.apply(parentTable);

			if (edge.isChildToParent(currentTable)) {
				// 子→父：current=child JOIN parent
				sql.append(" JOIN ").append(quote(parentTable)).append(" ").append(quote(parentAlias)).append(" ON ")
						.append(quote(childAlias)).append(".").append(quote(edge.fkColumn)).append(" = ")
						.append(quote(parentAlias)).append(".").append(quote(edge.pkColumn));
				currentTable = parentTable;
			} else {
				// 父→子：current=parent JOIN child
				sql.append(" JOIN ").append(quote(childTable)).append(" ").append(quote(childAlias)).append(" ON ")
						.append(quote(parentAlias)).append(".").append(quote(edge.pkColumn)).append(" = ")
						.append(quote(childAlias)).append(".").append(quote(edge.fkColumn));
				currentTable = childTable;
			}
		}

		final String filterCol = q.startColumn != null ? q.startColumn : "id";
		// 起点表无别名，限定符用表名
		sql.append(" WHERE ").append(quote(startTable)).append(".").append(quote(filterCol)).append(" = ")
				.append(fmtValue(filterValue));
		return sql.toString();
	}

	private static String fmtValue(Object v) {
		if (v instanceof Number)
			return v.toString();
		return "'" + String.valueOf(v).replace("'", "''") + "'";
	}

	/** 便捷：dsl + ir → SQL（内部完成 parse→path→build）。找不到路径抛异常。 */
	public String query(String dsl, ErdInfo ir, Object id) {
		final Query q = parseQuery(dsl);
		final List<FkEdge> path = findPath(q.startEntity, q.endEntity, inferEdges(ir));
		if (path == null)
			throw new IllegalStateException(
					"找不到从 " + tableName(q.startEntity) + " 到 " + tableName(q.endEntity) + " 的关系路径");
		return buildSql(q, path, id);
	}

	// ============================ 后端 2：DDL 生成 ============================

	/** 类型解析：key^type（或 ^{type} / :type）优先，否则默认 varchar(256)；xxx_id / id 用 INT。 */
	public String typeOf(TableMeta t, String key) {
		if (t.explicitType.containsKey(key))
			return t.explicitType.get(key); // id^bigint 等显式类型优先
		if (key.equals("id"))
			return "INT";
		if (key.endsWith("_id"))
			return "INT";
		return DEFAULT_TYPE;
	}

	/**
	 * id 主键为整型（INT/INTEGER/LONG/BIGINT，含 SMALLINT/MEDIUMINT/TINYINT）时可自增，输出
	 * AUTO_INCREMENT。
	 */
	static boolean autoIncrementable(String type) {
		if (type == null)
			return false;
		switch (type.trim().toLowerCase()) {
		case "int":
		case "integer":
		case "long":
		case "bigint":
		case "smallint":
		case "mediumint":
		case "tinyint":
			return true;
		default:
			return false;
		}
	}

	/** 列类型：外键列跟随父表 id 的类型（保证 REFERENCES 两侧类型一致），其余按 {@link #typeOf}。 */
	private String columnType(ErdInfo ir, TableMeta t, String k) {
		if (k.endsWith("_id")) {
			final String ref = tableName(k.substring(0, k.length() - 3));
			if (ir.containsKey(ref))
				return typeOf(ir.get(ref), "id");
		}
		return typeOf(t, k);
	}

	/**
	 * 依赖排序：让父表先于引用它的子表建表。 PostgreSQL / H2 会校验内联 REFERENCES 的目标表是否已存在， 顺序反了会直接失败。
	 */
	private List<String> ddlOrder(ErdInfo ir) {
		final List<String> all = new ArrayList<>(ir.keySet());
		final List<String> order = new ArrayList<>();
		final Set<String> done = new HashSet<>();
		while (order.size() < all.size()) {
			boolean progressed = false;
			for (String t : all) {
				if (done.contains(t))
					continue;
				boolean ready = true;
				for (String k : ir.get(t).keys) {
					if (!k.endsWith("_id"))
						continue;
					final String parent = tableName(k.substring(0, k.length() - 3));
					if (ir.containsKey(parent) && !done.contains(parent)) {
						ready = false;
						break;
					}
				}
				if (ready) {
					order.add(t);
					done.add(t);
					progressed = true;
				}
			}
			if (!progressed) { // 自引用 / 环形依赖：按现有顺序补齐，避免死循环
				for (String t : all)
					if (!done.contains(t)) {
						order.add(t);
						done.add(t);
					}
			}
		}
		return order;
	}

	/** 生成建表 DDL（白皮书 §10）。父表先于子表输出。 */
	public String defkeys2ddl(ErdInfo ir) {
		final StringBuilder sb = new StringBuilder();
		for (String name : ddlOrder(ir)) {
			final TableMeta t = ir.get(name);
			sb.append("CREATE TABLE ").append(quote(t.name)).append(" (\n");
			final List<String> cols = new ArrayList<>();
			for (String k : t.keys) {
				if (k.equals("id")) {
					final String idType = typeOf(t, k);
					String idCol = "  " + quote(k) + " " + idType + " PRIMARY KEY";
					if (autoIncrementable(idType))
						idCol += " AUTO_INCREMENT"; // 整型主键可自增（MySQL 语法）
					cols.add(idCol);
					continue;
				}
				String col = "  " + quote(k) + " " + columnType(ir, t, k);
				if (k.endsWith("_id")) {
					final String ref = tableName(k.substring(0, k.length() - 3));
					if (ir.containsKey(ref)) {
						col += " REFERENCES " + quote(ref) + "(" + quote("id") + ")";
						if (t.notNullKeys.contains(k))
							col += " NOT NULL";
					}
				} else if (t.notNullKeys.contains(k)) {
					col += " NOT NULL";
				}
				cols.add(col);
			}
			sb.append(String.join(",\n", cols)).append("\n);\n\n");
		}
		return sb.toString().trim();
	}

	/** 编译入口：一行 erdesc(defkeys 或 protofks) → 可执行句柄。自动判别前端形态。 */
	public Compiled compile(String erdl) {
		final boolean proto = erdl != null
				&& (erdl.contains("->") || erdl.contains("+") || erdl.contains("$entity") || erdl.contains("#entity"));
		return new Compiled(this, proto ? protofks2defkeys(erdl) : parseDefkeys(erdl));
	}

	/** 编译产物：绑定 IR，提供 query/ddl 的便捷门面。 */
	public static final class Compiled {
		public final ERDLEngine engine;
		public final ErdInfo ir;

		Compiled(ERDLEngine e, ErdInfo ir) {
			this.engine = e;
			this.ir = ir;
		}

		public String query(String dsl, Object id) {
			return engine.query(dsl, ir, id);
		}

		/**
		 * 简化查询
		 * 
		 * <pre>{@code
		 * final var perms_of = rbac_erd.<DFrame>sqlqueryGen("user,permission").apply(dataApp::sqldframe).apply("id");
		 * println("admin:1", perms_of.apply(1));
		 * }
		 * </pre>
		 * 
		 * @param <T>
		 * @param dsl: "start,target" 或者 "start -> target"
		 * @return
		 */
		public <T> Function<Function<String, T>, Function<String, Function<Object, T>>> sqlqueryGen(final String dsl) {
			final var ps = dsl.split("(\\s*,+\\s*)|(\\s*(-)+>\\s*)");
			return ps.length < 2 ? null : this.sqlqueryGen(ps[0], ps[1]);
		}

		/**
		 * 简化查询
		 * 
		 * <pre>{@code
		 * final var perms_of = rbac_erd.<DFrame>sqlqueryGen("user", "permission").apply(dataApp::sqldframe)
		 * 		.apply("id");
		 * println("admin:1", perms_of.apply(1));
		 * }
		 * </pre>
		 * 
		 * @param <T>
		 * @param start  开始表
		 * @param target 结束表
		 * @return
		 */
		public <T> Function<Function<String, T>, Function<String, Function<Object, T>>> sqlqueryGen(String start,
				String target) {
			return sqlhandler -> key -> value -> {
				return sqlhandler.apply(this.query("%s(%s)->%s".formatted(start, key, target), value));
			};
		}

		/**
		 * 路径信息
		 * 
		 * @param dsl: "start,target" 或者 "start -> target"
		 * @return
		 */
		public Stream<FkEdge> pathS(final String dsl) {
			return this.path(dsl).stream();
		}

		/**
		 * 路径信息
		 * 
		 * @param dsl: "start,target" 或者 "start -> target"
		 * @return
		 */
		public List<FkEdge> path(final String dsl) {
			final var ps = dsl.split("(\\s*,+\\s*)|(\\s*(-)+>\\s*)");
			return ps.length < 2 ? null : this.engine.findPath(ps[0], ps[1], this.edges());
		}

		/**
		 * 
		 * @param start
		 * @param target
		 * @return
		 */
		public List<FkEdge> path(final String start, final String target) {
			return this.engine.findPath(start, target, this.edges());
		}

		public String ddl() {
			return engine.defkeys2ddl(ir);
		}

		public List<FkEdge> edges() {
			return engine.inferEdges(ir);
		}

		public ErdInfo ir() {
			return ir;
		}
	}
}
