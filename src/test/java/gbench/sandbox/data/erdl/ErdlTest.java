package gbench.sandbox.data.erdl;

import static gbench.util.io.Output.println;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.List;
import java.util.Objects;
import java.util.ArrayList;
import java.util.LinkedHashMap;

import org.junit.jupiter.api.Test;

import static gbench.util.data.DataApp.IRecord.REC;
import static gbench.util.data.MyDataApp.ctsql;
import static gbench.util.data.MyDataApp.insql;
import static gbench.util.data.MyDataApp.upsql;

import gbench.util.array.INdarray;
import gbench.util.data.DataApp.DFrame;
import gbench.util.data.MyDataApp;
import gbench.util.data.erdl.ErdlEngine;
import gbench.util.data.erdl.Erds;

import static gbench.util.data.DataApp.IRecord;

import java.time.LocalDateTime;

/**
 * <pre>
 * erdesc（ER图的结构描述） <br>
 * 文件中为【defkeys模式：defined keys 定义键序列模式 】<br>
 * 它可以被【protofks模式：protocol foreign keys 外键约定模式】替代 <br>
 * 
 * 比如："user_role->[user+,role+];role_permission->[role+,permission+];$entity(id,name)"，其中:
 * $entity代表任意表。$entity(xxx,yyy) 表示应用到所有表，包括关系表的字段；#entity(xxx,yyy), 则只应用到实体表（非关系表）。
 * 例如: user_role->[user,role]中，user_role是典型的关系表，因为中括号里的parentTable数目大于1。
 * 我们把C2Ps结构，即C->[P1,P2,...]中P表(parentTable)的数目大于1时的C表(childTable)称为关系表,反之成为实体表. 
 * 换句话说，由于，a->[b] 这种结构Ps中只有一项，因此，我们不能确定a是关系表。但是，对应：结构b->[a,c]; b->[a,c,d]这种形式，b就必定是关系表！
 * 注意：关系表的概念是相对于一组特定的C2Ps结构来说的。因此，erdsc中的protofks表达本质上就是一组C2Ps集合.于是判断一个X是否关系表。要从erdsc
 * 整体来看，也就是只要C在某个特定关系C2Ps里被认定为关系表，那么，它在erdsc中就是关系表，反之，X就是实体表，接受#entity调控！
 * 
 * "->" 表示关系方向[childTable->parentTable],childTable持有parentTable的外键引用fk,
 * 即,childTable:fk->parentTable:pk, 此处是，t_user_role:user_id->t_user.id 和 t_user_role:role_id->t_role.id
 * 这里默认列fk外键采用的是"${entity}_id"的命名规范, 此外，每个表包括关系表都是一个"${entity}",也都有一个纯结构性pk主键id,用于对外建立拓扑联系
 * [user+,role+]表示t_user_role中对t_user,t_role的外键引用t_user_role.user_id,t_user_role.role_id
 * 有强约束(+的语义)NOT NULL绑定 ,反过来，user_role->[user+,role]，则表示role的外键引用，
 * t_user_role.role_id可为null（比喻用于对应提供默认权限）但是user_id有强约束！
 * 
 * protofks还可以专门指定&补充除了外键拓扑图以外的具体表的私有列名定义keys：
 * 比如：为user(account,password,phone,email)非关系拓扑图的私有属性key。
 * 可以通过编写一个转换函数protofks2defkeys，来完成protofks到defkeys的生成。这样erdesc， 就不仅可以描述erdinfo来生成queryplan，
 * 还可以生成DDL定义数据的表模式tableschema，此外，我们还可传入一个null的erdesc，让erd_parser自动从数据库中获得defkeys的erdinfo。
 * 只是，这需要获得数据库的全表读取权限。
 * 
 * 因此，defkeys的意义就有了两点：生成queryplan高效查询方案，另外，就是辅助(快速设计）数据建模。
 * 生成tableschema框架并生成复杂join表的SQL查询。
 * 
 * 本示例只做了queryplan。数据库建模的ddl尚未实现，但是它其实并不复杂，稍微有点难度的就是数据类型。
 * 这个其实可以参考VB语言的类型约定，比如：product(id%,code&,name$,amount@,weight!,size#) 
 * 它表示：id是Integer整型,code是Long长型,name是String字符串,amount是Currency,weight是单精度,size是双精度等。
 * 其实，最简单的方法就是  key^{defkey},里面直接定义数据类型。但是这样defkey就会复杂了，
 * 失去了dsl精简的初衷，其实默认一个类型比如：varchar(256).
 * 这样，product(description) <=> product(description^{varchar(256)}) 其实是最简单的！
 * 补充：后来发现field^{type}这个结构其实原远没有field:type更加简单因为type结构其实不会分复杂由此，定于"^"和":"相互替换,并且,大括号{} 可以省略！
 * 即entry(drcr^int,name^{varchar(64)},amount^{decimal(32,6)},create_time^{datetime}) 等价于这种简写方式：
 * entry(drcr:int,name:varchar(64),amount:decimal(32,6),create_time:datetime)
 * 
 * 此外,"user_role->[user+,role];role_permission->[role+,permission+];$entity(id,name)"其实还可简写成:"user+,role;role+,permission+;$entity(id,name)"
 * 但这样就有些太精简了，又不是很形象，所以做好二者混合，数据量特别多时采用"user+,role"模式是合适的，不多时使用"child->parent"模式。
 * 其实我们安还可以串联，"user+,role_+,permission;$entity(id,name)", "role_+"表示它与user关联时即t_user_role时可以为空的，但是，与permission关联是不能为空的
 * 而"user+,role+,permission;$entity(id,name)"直接重用强关联，表示role与user,permission关联时都不能为空！强调："user+,role+_,permission;$entity(id,name)"表示
 * 禁止重用强关联！即，role与user是强关联，但是，role与permission是弱关联！总之，"entity+"处于中间位置时+可以进行自动向后一位置传递！这里有一点儿R语言循环索引的味道！
 * </pre>
 */
public class ErdlTest {

	/**
	 * dataApp的数据库操作
	 */
	@Test
	public void qux() {
		final var zhangsan = REC("id", 1, "name", "zhangsan", "password", 1234556, "sex", "男", "birth",
				LocalDateTime.now().minusYears(10));
		final var ctsql = ctsql("t_user", zhangsan);
		final var insql = insql("t_user", zhangsan);
		final var upsql0 = upsql("t_user", zhangsan.set("password", 654321), "id", 1); // 全量更新
		final var upsql = upsql("t_user", zhangsan.filter("password").set("password", 654321), "id", 1);
		println("ctsql", ctsql);
		println("insql", insql);
		println("upsql0", upsql0);
		println("upsql", upsql);
		final var dataApp = new MyDataApp(h2_rec("erdl_qux"));
		dataApp.sqlexecute(ctsql);
		dataApp.sqlexecute(insql);
		println(dataApp.sqldframe("select * from t_user"));
		dataApp.sqlexecute(upsql);
		println(dataApp.sqldframe("select * from t_user"));
		dataApp.sqlexecute("delete from t_user"); // 删除数据
		println(dataApp.sqldframe("select * from t_user"));
		dataApp.sqlexecute(insql); // 再次插入数据
		println(dataApp.sqldframe("select * from t_user"));

	}

	@Test
	public void quz() {
		final var dataApp = new MyDataApp(h2_rec("erdl_quz"));

		// $entity(id:BIGINT,name)旨在用$entity设置id类型(尽管id是必须字段)。role_+表明左侧user_role关系中role_id无限制但右侧role_permission里需notnull
		final var erdesc = "user+,role_+,permission+;$entity(id:BIGINT,name);#entity(description:text);user(account,password);permission(url,flag:boolean)";
		final var rbac_erd = Erds.of(erdesc); // Role-Based Access Control 的 ER模型

		// ERD 定义
		println("erdesc", erdesc); // ERD 模型描述
		println("ddl", rbac_erd.ddl()); // 数据库定义：表模式
		dataApp.sqlexecute(rbac_erd.ddl()); // 写入数据库模式

		// 数据配置
		final var datalines = """
						user : 用户表
						#id	#name	#account	#password
						1,	管理员,	admin,		123456
						2,	张三,		zhangsan,	123456
						3,	李四,		lisi,		123456

						role : 角色表
						#id	#name
						1,	管理员
						2,	销售
						3,	会计

						user_role : 用户角色表
						#id	#name		#user_id	#role_id
						1,	管理员/管理员,	1,			1
						2,	张三/销售,		2,			2
						3,	李四/会计,		3,			3

						permission : 权限表
						#id	#name	#description	#url			#flag
						1,	开单,		开单,				/saleordereq,	1
						2,	出差,		出差,				/travalreq, 	1
						3,	记账,		记账,				/acct,			1
						4,	报表,		报表,				/fstmt,			1

						role_permission : 角色权限
						#name		#role_id	#permission_id
						管理员/开单,	1,			1
						管理员/出差,	1,			2
						管理员/记账,	1,			3
						管理员/报表,	1,			4

						销售/开单,		2,			1
						销售/出差,		2,			2

						会计/记账,		3,			3
						会计/报表,		3,			4
				""".split("\n");

		final var tbldatas = new LinkedHashMap<String, List<IRecord>>(); // 表数据
		final var ar = new AtomicReference<String>(); // 当前数据分组标识：表作用域的名称容器
		final var rbs = REC(); // 表记录构建器集合 [(tbl:表名,rb:数据构建器)]
		final var tblpattern = Pattern.compile("^\\s*([-_a-zA-Z0-9]+)\\s*:(.*)$"); // 表名模式,只标记":"前面的部分作表名，后面的予以忽略
		final var keypattern = Pattern.compile("#([-_a-zA-Z0-9]+)"); // 键名模式
		final Predicate<String> pred_tbl = line -> Optional.ofNullable(tblpattern.matcher(line)) // 检测是否是一个表名
				.map(m -> m.matches() ? m.group(1) : null).map(q -> ar.updateAndGet(p -> { // 更新而后再读取：p旧值,q新值
					println("【表域切换 : %s -> %s】".formatted(null == p ? "NONE" : p, q));
					return q; // 返回最新值
				})).isPresent(); // 表名检测
		final Predicate<String> pred_comment = line -> { // 判断是否是空行或表名并带有副作用：探测表名与数据表模式定义行，维护&更新表作用域ar和表记录构建器集合rbs！
			final var matcher = keypattern.matcher(line); // 键名模式
			final Supplier<String> keyreader = () -> matcher.find() ? matcher.group(1) : null; // 键名读取器
			final var keys = Stream.iterate(keyreader.get(), Objects::nonNull, e -> keyreader.get()).toArray();
			Optional.ofNullable(keys).map(ks -> ks.length > 0 ? ks : null) // 仅当键值非空是及逆行构建器转换
					.map(IRecord::rb).ifPresent(rb -> rbs.add(ar.get(), rb)); // 强制覆盖使用最新rb
			return line.matches("^(\\s*)|(\\s*#+.*)$") || pred_tbl.test(line); // 过滤注释以及表名
		}; // pred_comment
		Stream.of(datalines).filter(pred_comment.negate()).map(String::strip) // 过滤空行并去除首尾空白
				.peek(e -> println("{%s -> [%s]}".formatted(ar.get(), e))) // 查看过程信息
				.forEach(e -> rbs.opt(ar.get(), MyDataApp.Builder.class) // 提取表记录构建器
						.map(rb -> rb.get(e.split("[,\\s\\t]+"))) // 生成表记录
						.ifPresent(tbldatas.computeIfAbsent(ar.get(), k -> new ArrayList<>())::add)); // 把记录登记到表数据
		tbldatas.forEach((tblname, recs) -> dataApp.sqlexecute(println(insql("t_%s".formatted(tblname), recs)))); // 查看数据库插入语句

		println("show tables", dataApp.sqldframe("show tables"));
		println("---");
		println("user(id)->permission:1", dataApp.sqldframe(rbac_erd.query("user(id)->permission", 1)));
		final var perms_of = rbac_erd.<DFrame>sqlqueryGen("user,permission").apply(dataApp::sqldframe).apply("id");
		final DFrame userdfm; // 用户数据
		println("t_user", userdfm = dataApp.sqldframe("select * from t_user limit 5"));
		userdfm.forEach(user -> { // 查询各个用户的权限
			println("---");
			final var userid = user.i4("id");
			println("id:%s permissions".formatted(userid), perms_of.apply(userid));
			final var username = user.str("name");
			final String queryByName;
			println("sql:user->permission", queryByName = rbac_erd.sql("user(name)->permission", username));
			println("name:%s permissions".formatted(user.str("name")), dataApp.sqldframe(queryByName));
		}); // forEach

		println("perms[id:1]", rbac_erd.sqlqueryGen(dataApp::sqldframe).apply("user->permission").apply("id").apply(1));
		println("perms[李四]", rbac_erd.sqlqueryGen2(dataApp::sqldframe).apply("user->permission").apply("name", "李四"));

		println("admin:1", perms_of.apply(1));
		println("sale:2", perms_of.apply(2));
		println("acct:3", perms_of.apply(3));
		println("---");
		println("path:user->role", rbac_erd.path("user->role"));
		println("---");
		println("path:user->permission", rbac_erd.pathS("user->permission").collect(INdarray.ndclc()) //
				.map((i, e) -> e.toString(i < 1)) // 第一个节点转成parent->child模式
				.collect(Collectors.joining(",")));
	}

	@Test
	public void foo() {
		final var erd = Erds.of("user+,role+,permission+;$entity(id,name)");
		final var sql_id = erd.query("user(id)->permission", 1);
		final var sql_name = erd.query("user(name)->permission", "zhangsan");
		erd.findPath("user", "permission", erd.edges());
		println("sql_id", sql_id);
		println("sql_name", sql_name);

		// println("erd", erd.ddl());
	}

	@Test
	public void bar() {
		final var erdl = new ErdlEngine();
		Stream.of("user" //
				, "user;#entity(name,sex)"//
				, "user,role" //
				, "user->role"//
				, "user->[role]"//
				, "user->[role];role->[permission];$entity(name,description)"//
				, "a->b;b,c,d;$entity(name,description)"//
				, "a->b;b,c,d;#entity(name,description)"//
				, """
								post->[topic,user];entry->ledger;
								#entity(name^varchar(64));
								$entity(create_time:datetime);
								entry(drcr^integer, amount^{decimal(30,5), description^text});
								post(thumb^int, content:text)
						""" /* post 是关系表，不会增加name字段 */

				, """
								post->[topic,user];entry->ledger;
								#entity(name:varchar(64));
								$entity(create_time:datetime);
								entry(drcr:integer, amount:{decimal(30,5), description:text});
								post(thumb:int, content:text)
						""" /* post 是关系表，不会增加name字段 */

		).map(String::strip).forEach(erdesc -> {
			println("--------------------------------------------------");
			println("erdesc", erdesc);
			final var erd = erdl.compile(erdesc);
			println("ddl", erd.ddl());
		});
	}

	public static IRecord h2_rec(final String dbname) {
		final IRecord h2_rec = IRecord.REC("url",
				String.format("jdbc:h2:mem:%s2;MODE=MYSQL;DB_CLOSE_DELAY=-1;database_to_upper=false;",
						Optional.ofNullable(dbname).orElse("malonylcoa_erdl")),
				"driver", "org.h2.Driver", "user", "root", "password", "123456");
		return h2_rec;
	}

}
