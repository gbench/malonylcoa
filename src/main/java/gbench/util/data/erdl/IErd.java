package gbench.util.data.erdl;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import gbench.util.data.erdl.ErdlEngine.ErdInfo;
import gbench.util.data.erdl.ErdlEngine.FkEdge;

/**
 * Interface for Entity Relation Definations <br>
 * 实体关系模型的接口trait
 */
public interface IErd {

	/**
	 * 
	 * @return
	 */
	ErdlEngine engine();

	/**
	 * 
	 * @return
	 */
	ErdInfo erdInfo();

	/**
	 * 
	 * @param start
	 * @param target
	 * @param edges
	 * @return
	 */
	default List<FkEdge> findPath(String start, String target, List<FkEdge> edges) {
		return this.engine().findPath(start, target, edges);
	}

	/**
	 * 查询sql语句
	 * 
	 * @param dsl
	 * @param id
	 * @return
	 */
	default String query(final String dsl, final Object id) {
		return this.engine().query(dsl, this.erdInfo(), id);
	}

	/**
	 * 查询sql语句(query的别名）
	 * 
	 * @param dsl
	 * @param id
	 * @return
	 */
	default String sql(final String dsl, final Object id) {
		return this.query(dsl, id);
	}

	/**
	 * 简化查询
	 * 
	 * <pre>{@code
	 * println("name[张三]", rbac_erd.sqlqueryGen(dataApp::sqldframe).apply("user->permission").apply("name").apply("张三")));
	 * }
	 * </pre>
	 * 
	 * @param <T>
	 * @param dsl: "start,target" 或者 "start -> target"
	 * @return
	 */
	default <T> Function<String, Function<String, Function<Object, T>>> sqlqueryGen(Function<String, T> sqlhandler) {
		return dsl -> key -> this.<T>sqlqueryGen(dsl).apply(sqlhandler).apply(key);
	}

	/**
	 * 简化查询
	 * 
	 * <pre>{@code
	 * println("name[李四]", rbac_erd.sqlqueryGen2(dataApp::sqldframe).apply("user->permission").apply("name", "李四"));
	 * }
	 * </pre>
	 * 
	 * @param <T>
	 * @param dsl: "start,target" 或者 "start -> target"
	 * @return
	 */
	default <T> Function<String, BiFunction<String, Object, T>> sqlqueryGen2(Function<String, T> sqlhandler) {
		return (dsl) -> (key, value) -> this.<T>sqlqueryGen(dsl).apply(sqlhandler).apply(key).apply(value);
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
	default <T> Function<Function<String, T>, Function<String, Function<Object, T>>> sqlqueryGen(final String dsl) {
		final var ps = dsl.split("(\\s*,+\\s*)|(\\s*(-)+>\\s*)");
		return ps.length < 2 ? null : this.sqlqueryGen(ps[0], ps[1]);
	}

	/**
	 * 简化查询
	 * 
	 * <pre>{@code
	 * final var perms_of = rbac_erd.<DFrame>sqlqueryGen("user", "permission").apply(dataApp::sqldframe).apply("id");
	 * println("admin:1", perms_of.apply(1));
	 * }
	 * </pre>
	 * 
	 * @param <T>
	 * @param start  开始表
	 * @param target 结束表
	 * @return
	 */
	default <T> Function<Function<String, T>, Function<String, Function<Object, T>>> sqlqueryGen(final String start,
			final String target) {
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
	default Stream<FkEdge> pathS(final String dsl) {
		return this.path(dsl).stream();
	}

	/**
	 * 路径信息
	 * 
	 * @param dsl: "start,target" 或者 "start -> target"
	 * @return
	 */
	default List<FkEdge> path(final String dsl) {
		final var ps = dsl.split("(\\s*,+\\s*)|(\\s*(-)+>\\s*)");
		return ps.length < 2 ? null : this.engine().findPath(ps[0], ps[1], this.edges());
	}

	/**
	 * 
	 * @param start
	 * @param target
	 * @return
	 */
	default List<FkEdge> path(final String start, final String target) {
		return this.engine().findPath(start, target, this.edges());
	}

	/**
	 * 定义语句 <br>
	 * 返回每个表的创建语句create table
	 * 
	 * @return [(table,ddl)]
	 */
	default Map<String, String> ddls() {
		return this.engine().defkeys2ddls(this.erdInfo());
	}

	/**
	 * 数据定义语句 all in one
	 * 
	 * @return
	 */
	default String ddl() {
		return this.ddls().values().stream().collect(Collectors.joining(";\n\n"));
	}

	/**
	 * 
	 * @return
	 */
	default List<FkEdge> edges() {
		return this.engine().inferEdges(this.erdInfo());
	}

}
