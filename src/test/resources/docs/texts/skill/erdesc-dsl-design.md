# ERDesc DSL 设计文档

> 版本：v0.1  
> 状态：架构设计 / 可落地原型  
> 适用范围：Java 数据访问体系、`IRecord` / `DFrame`、`queryplan`、`ErDslHelper`、H2 / MySQL 兼容查询与 DDL 生成

---

## 1. 设计目标

ERDesc 用于在 Java 数据访问体系中，以紧凑的文本描述实体、字段、外键和查询路径，并完成以下工作：

1. 将协议化的实体关系描述转换为显式的 `defkeys_erdesc`。
2. 解析实体字段并构造 `erdinfo`。
3. 根据 `xxx_id` 命名约定或显式外键元数据推导关系图。
4. 根据查询 DSL 执行 BFS 路径搜索。
5. 生成带表别名、列引用和 `JOIN` 方向的 SQL。
6. 将 SQL 执行结果封装为 `DFrame`。
7. 根据同一份实体和外键元数据生成 `CREATE TABLE`、`NOT NULL`、主键和外键约束。

核心原则是：

> DSL 只负责实体、字段、外键、查询路径和存在性等骨架语义；字段类型、索引、级联策略、业务校验、权限控制和事务一致性由独立层负责。

---

## 2. 总体架构

```text
protofks_erdesc
      │
      │ protofks2defkeys()
      ▼
DefKeySchema
      ├── erdesc: defkeys_erdesc
      │       │
      │       │ erd_parser
      │       ▼
      │   erdinfo / IRecord
      │       │
      │       │ queryplan
      │       ▼
      │   QueryPlan / Query
      │       │
      │       │ inferEdges() + findPath()
      │       ▼
      │   JOIN 路径
      │       │
      │       │ buildSql()
      │       ▼
      │   SQL
      │       │
      │       │ hrApp.sqldframe(sql)
      │       ▼
      │   DFrame
      │
      └── ddl()
              │
              ▼
          CREATE TABLE / FOREIGN KEY
```

`queryplan` 不直接理解 `protofks_erdesc`。它只消费转换后的 `defkeys_erdesc` 或 `erdinfo`，从而保持查询计划层的单一职责。

---

## 3. 两层 ER 描述

### 3.1 `protofks_erdesc`

`protofks_erdesc` 是协议外键层，重点表达：

- 实体有哪些自定义字段；
- 每个实体默认拥有 `id`、`name`；
- 子表持有哪些外键；
- 外键是否为强引用，即是否 `NOT NULL`。

示例：

```text
protofks_erdesc:
user_role->[user+,role+];
role_permission->[role+,permission+];
$ENTITY(id,name);
user(account,word,phone,weixin,birth,address);
permission(path,url,params)
```

语义如下：

| 声明 | 含义 |
|---|---|
| `$ENTITY(id,name)` | 所有实体默认包含 `id`、`name` |
| `user(account,...)` | `user` 实体除默认字段外，还有自定义字段 |
| `user_role->[user+,role+]` | `user_role` 是子表，持有 `user_id`、`role_id` |
| `user+` | `user_role.user_id NOT NULL` |
| `user` | `user_role.user_id` 允许为 `NULL` |
| `role_permission->[role+,permission+]` | `role_permission` 持有 `role_id`、`permission_id`，且均非空 |

### 3.2 `defkeys_erdesc`

`defkeys_erdesc` 是显式字段定义层，供现有 `erd_parser` 和 `queryplan` 使用。

转换结果：

```text
t_user(id,name,account,word,phone,weixin,birth,address);
t_role(id,name);
t_user_role(id,name,user_id,role_id);
t_permission(id,name,path,url,params);
t_role_permission(id,name,role_id,permission_id);
```

约定：

- 逻辑实体名 `user` 对应物理表 `t_user`。
- 外键列默认命名为 `${parent}_id`。
- 主键默认命名为 `id`。
- `defkeys_erdesc` 主要表达字段集合，不直接表达 `NOT NULL` 和外键约束。

因此，若要生成完整 DDL，`protofks2defkeys()` 不能只返回字符串，还应返回结构化外键元数据。

---

## 4. 实体、字段与外键约定

### 4.1 实体命名

```text
${entity}  →  t_${entity}
```

例如：

```text
user            → t_user
user_role       → t_user_role
role_permission → t_role_permission
```

### 4.2 默认字段

```text
$ENTITY(id,name)
```

表示每个实体默认具有：

```sql
id BIGINT NOT NULL,
name VARCHAR(255)
```

`$ENTITY` 可以被覆盖，但当前版本建议只支持默认字段列表，不支持复杂类型。

### 4.3 自定义字段

```text
user(account,word,phone,weixin,birth,address);
```

表示 `t_user` 的完整字段集合为：

```text
id, name, account, word, phone, weixin, birth, address
```

字段去重规则：

1. 先加入 `$ENTITY` 默认字段；
2. 再加入实体自定义字段；
3. 最后加入该实体作为子表时的外键字段；
4. 重复字段只保留第一次出现的顺序。

### 4.4 外键协议

```text
child->[parent+,parent];
```

其中：

- `child` 是持有外键的子表；
- `parent` 是被引用的父实体；
- `parent+` 表示 `child.parent_id NOT NULL`；
- `parent` 不带 `+`，表示外键允许 `NULL`。

示例：

```text
user_role->[user+,role+];
```

等价于：

```sql
user_id BIGINT NOT NULL,
role_id BIGINT NOT NULL
```

以及：

```sql
FOREIGN KEY (user_id) REFERENCES t_user(id),
FOREIGN KEY (role_id) REFERENCES t_role(id)
```

### 4.5 外键方向

外键方向采用 C++ 指针类比：

```text
X -> Y
```

表示：

> `X` 持有指向 `Y` 的持久化指针，即 `X.y_id` 引用 `Y.id`。

例如：

```text
order -> user+
```

表示：

```text
t_order.user_id NOT NULL
```

并且：

```sql
FOREIGN KEY (user_id) REFERENCES t_user(id)
```

### 4.6 多对多

普通多对多关系建议显式建模为中间表：

```text
user_role->[user+,role+];
```

如果中间表只有外键，没有独立业务字段，可以由协议自动生成：

```text
t_user_role(id,name,user_id,role_id)
```

如果中间表具有独立主键、业务字段、审计字段或唯一约束，则应显式声明：

```text
user_role(id,name,user_id,role_id,created_at,created_by);
```

不建议在当前版本中用 `A~B` 隐式生成匿名中间表，因为它会隐藏中间表字段、索引、约束和业务语义。

---

## 5. 查询 DSL

当前查询 DSL 形式为：

```text
startEntity(startColumn)=value? -> endEntity?
```

示例：

```text
user(id)->permission
```

含义：

- 从 `user` 实体开始；
- 使用 `id` 作为过滤列；
- 过滤值由 `queryplan.apply(erdinfo).apply(id)` 传入；
- 最终返回 `permission` 实体的结果；
- 若终点后带 `?`，表示结果是集合。

当前 `Query` 记录可定义为：

```java
public record Query(
        String startEntity,
        String startColumn,
        String endEntity,
        boolean multi
) {}
```

调用形式：

```java
DFrame result = queryplan
        .apply("user(id)->permission")
        .apply(erdinfo)
        .apply(1);
```

---

## 6. 关系图与路径搜索

### 6.1 外键边

从 `defkeys_erdesc` 推导的外键边：

```java
public record FkEdge(
        String childTable,
        String fkColumn,
        String parentTable,
        String pkColumn
) {}
```

例如：

```text
t_user_role.user_id -> t_user.id
t_user_role.role_id -> t_role.id
t_role_permission.role_id -> t_role.id
t_role_permission.permission_id -> t_permission.id
```

### 6.2 无向图

查询路径搜索时，外键边应视为无向边。

对于：

```text
t_user_role.user_id -> t_user.id
```

既可以从 `t_user` 走到 `t_user_role`，也可以从 `t_user_role` 走到 `t_user`。

BFS 节点必须使用完整物理表名：

```text
t_user
t_user_role
t_role
t_role_permission
t_permission
```

不能使用逻辑名 `user`、`role` 作为图节点，否则会出现：

```text
找不到从 user 到 permission 的关系路径
```

### 6.3 示例路径

查询：

```text
user(id)->permission
```

转换为物理表后，路径为：

```text
t_user
  <- t_user_role
  -> t_role
  <- t_role_permission
  -> t_permission
```

其中：

- `t_user -> t_user_role`：从父表反向进入子表；
- `t_user_role -> t_role`：从子表正向进入父表；
- `t_role -> t_role_permission`：从父表反向进入子表；
- `t_role_permission -> t_permission`：从子表正向进入父表。

### 6.4 BFS 回溯注意事项

回溯时应使用当前节点 `node` 判断边的另一端，而不是固定使用循环开始时的 `current`：

```java
String next = edge.other(node);
```

否则在多跳路径中可能把当前节点判断错误，导致路径回溯失败。

---

## 7. SQL 生成

### 7.1 表名、别名和列名必须引用

H2 中，未加反引号的 `permission` 会被当作真实表名，而不是别名。因此：

```sql
SELECT permission.*
```

可能报错：

```text
Table "permission" not found
```

正确形式：

```sql
SELECT `permission`.*
```

所有表名、别名和列名均应通过 `quote()` 处理：

```java
private static String quote(String identifier) {
    return "`" + identifier.replace("`", "``") + "`";
}
```

### 7.2 JOIN 方向

对于每一条边，需要判断当前节点是子表还是父表。

#### 当前节点是子表

例如当前在 `t_user_role`，要走到 `t_user`：

```sql
JOIN `t_user` `user`
  ON `user`.`id` = `userrole`.`user_id`
```

#### 当前节点是父表

例如当前在 `t_user`，要走到 `t_user_role`：

```sql
JOIN `t_user_role` `userrole`
  ON `userrole`.`user_id` = `user`.`id`
```

### 7.3 预期 SQL

查询：

```text
user(id)->permission
```

参数：

```text
id = 1
```

生成 SQL：

```sql
SELECT DISTINCT `permission`.*
FROM `t_user` `user`
JOIN `t_user_role` `userrole`
  ON `userrole`.`user_id` = `user`.`id`
JOIN `t_role` `role`
  ON `role`.`id` = `userrole`.`role_id`
JOIN `t_role_permission` `rolepermission`
  ON `rolepermission`.`role_id` = `role`.`id`
JOIN `t_permission` `permission`
  ON `permission`.`id` = `rolepermission`.`permission_id`
WHERE `user`.`id` = 1
```

### 7.4 参数化

当前原型可以直接拼接整数参数，但生产版本应使用预编译参数绑定。尤其是字符串、日期、复合主键和多条件查询，不应直接拼接用户输入。

建议后续将 `buildSql()` 改为返回：

```java
public record SqlPlan(
        String sql,
        List<Object> parameters
) {}
```

---

## 8. `protofks2defkeys`

### 8.1 输入输出

输入：

```text
user_role->[user+,role+];
role_permission->[role+,permission+];
$ENTITY(id,name);
user(account,word,phone,weixin,birth,address);
permission(path,url,params)
```

输出：

```text
t_user(id,name,account,word,phone,weixin,birth,address);
t_role(id,name);
t_user_role(id,name,user_id,role_id);
t_permission(id,name,path,url,params);
t_role_permission(id,name,role_id,permission_id);
```

### 8.2 结构化结果

为了保留 `NOT NULL` 和外键信息，建议返回：

```java
public record FkRef(
        String parent,
        String column,
        boolean notNull
) {}

public record EntitySchema(
        String entity,
        List<String> columns,
        List<FkRef> foreignKeys
) {}

public record DefKeySchema(
        String erdesc,
        Map<String, EntitySchema> entities
) {}
```

其中：

- `erdesc` 用于现有 `erd_parser`；
- `entities` 用于 DDL 生成、显式关系图和后续校验。

### 8.3 参考实现

```java
public static DefKeySchema protofks2defkeys(String protoErdesc) {
    final Map<String, EntitySchema> entities =
            new LinkedHashMap<>();

    List<String> defaultFields = List.of("id", "name");

    for (String rawLine : protoErdesc.split("[\n;]+")) {
        String line = rawLine.trim();

        if (line.isEmpty() || line.startsWith("#")) {
            continue;
        }

        int commentIndex = line.indexOf('#');
        if (commentIndex >= 0) {
            line = line.substring(0, commentIndex).trim();
        }

        if (line.isEmpty()) {
            continue;
        }

        if (line.startsWith("$ENTITY")) {
            defaultFields = parseFieldList(line);
            continue;
        }

        if (line.contains("->")) {
            parseRelation(line, entities);
            continue;
        }

        if (line.matches("^[A-Za-z0-9_]+\\s*\\(.*\\)\\s*$")) {
            String entity = parseEntityName(line);
            List<String> fields = parseFieldList(line);

            EntitySchema schema = entities.computeIfAbsent(
                    entity,
                    e -> new EntitySchema(
                            e,
                            new ArrayList<>(),
                            new ArrayList<>()
                    )
            );

            schema.columns().addAll(fields);
        }
    }

    final Map<String, List<String>> finalColumns =
            new LinkedHashMap<>();

    for (Map.Entry<String, EntitySchema> entry
            : entities.entrySet()) {

        String entity = entry.getKey();
        EntitySchema schema = entry.getValue();

        LinkedHashSet<String> columns = new LinkedHashSet<>();

        columns.addAll(defaultFields);
        columns.addAll(schema.columns());

        for (FkRef fk : schema.foreignKeys()) {
            columns.add(fk.column());
        }

        finalColumns.put(
                entity,
                new ArrayList<>(columns)
        );
    }

    StringBuilder erdesc = new StringBuilder();

    for (Map.Entry<String, List<String>> entry
            : finalColumns.entrySet()) {

        erdesc.append("t_")
              .append(entry.getKey())
              .append("(")
              .append(String.join(",", entry.getValue()))
              .append(");\n");
    }

    return new DefKeySchema(
            erdesc.toString(),
            entities
    );
}
```

辅助方法：

```java
private static List<String> parseFieldList(String line) {
    int start = line.indexOf('(');
    int end = line.lastIndexOf(')');

    if (start < 0 || end <= start) {
        throw new IllegalArgumentException(
                "非法字段声明: " + line
        );
    }

    String body = line.substring(start + 1, end);

    return Arrays.stream(body.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .toList();
}

private static String parseEntityName(String line) {
    int start = 0;

    while (start < line.length()
            && !Character.isLetterOrDigit(line.charAt(start))
            && line.charAt(start) != '_') {
        start++;
    }

    int end = start;

    while (end < line.length()
            && (Character.isLetterOrDigit(line.charAt(end))
            || line.charAt(end) == '_')) {
        end++;
    }

    return line.substring(start, end);
}

private static void parseRelation(
        String line,
        Map<String, EntitySchema> entities
) {
    String[] parts = line.split("->", 2);

    if (parts.length != 2) {
        throw new IllegalArgumentException(
                "非法外键关系: " + line
        );
    }

    String child = parts[0].trim();
    String right = parts[1].trim();

    if (right.startsWith("[") && right.endsWith("]")) {
        right = right.substring(1, right.length() - 1);
    }

    EntitySchema childSchema = entities.computeIfAbsent(
            child,
            e -> new EntitySchema(
                    e,
                    new ArrayList<>(),
                    new ArrayList<>()
            )
    );

    for (String ref : right.split(",")) {
        String item = ref.trim();

        if (item.isEmpty()) {
            continue;
        }

        boolean notNull = item.endsWith("+");

        String parent = notNull
                ? item.substring(0, item.length() - 1)
                : item;

        childSchema.foreignKeys().add(
                new FkRef(
                        parent,
                        parent + "_id",
                        notNull
                )
        );
    }
}
```

---

## 9. DDL 生成

### 9.1 设计原则

`ddl()` 接收结构化的 `DefKeySchema`，而不是只接收 `defkeys_erdesc` 字符串。

原因是：

- `defkeys_erdesc` 可以表达字段；
- 但不能表达 `NOT NULL`；
- 也不能表达外键约束名称和引用关系。

建议拆成：

```java
public static String createTables(DefKeySchema schema)
public static String createForeignKeys(DefKeySchema schema)
public static String ddl(DefKeySchema schema)
```

`ddl()` 内部依次调用建表和外键生成。

### 9.2 参考实现

```java
public static String ddl(DefKeySchema schema) {
    return createTables(schema)
            + "\n"
            + createForeignKeys(schema);
}

public static String createTables(DefKeySchema schema) {
    StringBuilder sql = new StringBuilder();

    for (Map.Entry<String, EntitySchema> entry
            : schema.entities().entrySet()) {

        String entity = entry.getKey();
        List<String> columns = finalColumns(schema, entity);

        sql.append("CREATE TABLE IF NOT EXISTS ")
           .append(quote(tableName(entity)))
           .append(" (\n");

        for (String column : columns) {
            sql.append("  ")
               .append(quote(column))
               .append(" ")
               .append(columnType(column));

            if ("id".equals(column)) {
                sql.append(" NOT NULL");
            }

            FkRef fk = findFk(schema, entity, column);

            if (fk != null && fk.notNull()) {
                sql.append(" NOT NULL");
            }

            sql.append(",\n");
        }

        sql.append("  PRIMARY KEY (")
           .append(quote("id"))
           .append(")\n");

        sql.append(");\n\n");
    }

    return sql.toString();
}

public static String createForeignKeys(DefKeySchema schema) {
    StringBuilder sql = new StringBuilder();

    for (Map.Entry<String, EntitySchema> entry
            : schema.entities().entrySet()) {

        String child = entry.getKey();

        for (FkRef fk : entry.getValue().foreignKeys()) {
            String constraintName =
                    "fk_" + child + "_" + fk.column();

            sql.append("ALTER TABLE ")
               .append(quote(tableName(child)))
               .append(" ADD CONSTRAINT ")
               .append(quote(constraintName))
               .append(" FOREIGN KEY (")
               .append(quote(fk.column()))
               .append(") REFERENCES ")
               .append(quote(tableName(fk.parent())))
               .append("(")
               .append(quote("id"))
               .append(");\n");
        }
    }

    return sql.toString();
}
```

辅助方法：

```java
private static List<String> finalColumns(
        DefKeySchema schema,
        String entity
) {
    EntitySchema source = schema.entities().get(entity);

    LinkedHashSet<String> columns = new LinkedHashSet<>();

    columns.add("id");
    columns.add("name");

    if (source != null) {
        columns.addAll(source.columns());

        for (FkRef fk : source.foreignKeys()) {
            columns.add(fk.column());
        }
    }

    return new ArrayList<>(columns);
}

private static FkRef findFk(
        DefKeySchema schema,
        String entity,
        String column
) {
    EntitySchema entitySchema = schema.entities().get(entity);

    if (entitySchema == null) {
        return null;
    }

    return entitySchema.foreignKeys()
            .stream()
            .filter(fk -> fk.column().equals(column))
            .findFirst()
            .orElse(null);
}

private static String columnType(String column) {
    if ("id".equals(column)
            || column.endsWith("_id")) {
        return "BIGINT";
    }

    return "VARCHAR(255)";
}

private static String tableName(String entity) {
    return entity.startsWith("t_")
            ? entity
            : "t_" + entity;
}

private static String quote(String identifier) {
    return "`" + identifier.replace("`", "``") + "`";
}
```

### 9.3 生成结果

```sql
CREATE TABLE IF NOT EXISTS `t_user` (
  `id` BIGINT NOT NULL,
  `name` VARCHAR(255),
  `account` VARCHAR(255),
  `word` VARCHAR(255),
  `phone` VARCHAR(255),
  `weixin` VARCHAR(255),
  `birth` VARCHAR(255),
  `address` VARCHAR(255),
  PRIMARY KEY (`id`)
);

CREATE TABLE IF NOT EXISTS `t_user_role` (
  `id` BIGINT NOT NULL,
  `name` VARCHAR(255),
  `user_id` BIGINT NOT NULL,
  `role_id` BIGINT NOT NULL,
  PRIMARY KEY (`id`)
);

ALTER TABLE `t_user_role`
  ADD CONSTRAINT `fk_user_role_user_id`
  FOREIGN KEY (`user_id`) REFERENCES `t_user`(`id`);

ALTER TABLE `t_user_role`
  ADD CONSTRAINT `fk_user_role_role_id`
  FOREIGN KEY (`role_id`) REFERENCES `t_role`(`id`);
```

### 9.4 外键创建顺序

当前实现先创建全部表，再统一添加外键，因此不要求父表必须先于子表创建。

如果使用 `CREATE TABLE` 内联外键，则必须保证父表先创建。对于存在循环外键的情况，应采用：

1. 先创建所有表；
2. 再通过 `ALTER TABLE ADD CONSTRAINT` 添加外键；
3. 必要时在迁移脚本中临时关闭外键检查。

---

## 10. 与 `queryplan` 的集成

### 10.1 调用链

```java
String protoErdesc = """
        user_role->[user+,role+];
        role_permission->[role+,permission+];
        $ENTITY(id,name);
        user(account,word,phone,weixin,birth,address);
        permission(path,url,params)
        """;

ErDslHelper.DefKeySchema schema =
        ErDslHelper.protofks2defkeys(protoErdesc);

String defKeysErdesc = schema.erdesc();

IRecord erdinfo = erd_parser.apply(defKeysErdesc);

DFrame result = queryplan
        .apply("user(id)->permission")
        .apply(erdinfo)
        .apply(1);
```

### 10.2 DDL 调用

```java
String ddl = ErDslHelper.ddl(schema);

System.out.println(ddl);
```

### 10.3 `erd_parser` 的职责

`erd_parser` 负责把：

```text
t_user(id,name,account);
```

解析为 `IRecord`，例如：

```json
{
  "name": "t_user",
  "keys": ["id", "name", "account"]
}
```

当前 `queryplan` 主要依赖：

- 表名；
- 字段列表；
- `xxx_id` 外键命名约定。

如果后续希望完全由显式关系驱动，`erd_parser` 还应保留：

```json
{
  "name": "t_user_role",
  "keys": ["id", "name", "user_id", "role_id"],
  "fks": [
    {
      "column": "user_id",
      "parent": "user",
      "notNull": true
    },
    {
      "column": "role_id",
      "parent": "role",
      "notNull": true
    }
  ]
}
```

---

## 11. `ErDslHelper` 建议的公开 API

```java
public final class ErDslHelper {

    private ErDslHelper() {
    }

    // 协议外键 -> 显式字段定义 + 外键元数据
    public static DefKeySchema protofks2defkeys(
            String protoErdesc
    ) {
        // ...
    }

    // 从 defkeys 文本推导外键边
    public static List<FkEdge> inferEdges(
            IRecord erdinfo
    ) {
        // ...
    }

    // BFS 查找表路径
    public static List<EdgeNode> findPath(
            List<FkEdge> edges,
            String startTable,
            String endTable
    ) {
        // ...
    }

    // 解析查询 DSL
    public static Query parseQuery(String dsl) {
        // ...
    }

    // 生成查询 SQL
    public static String buildSql(
            Query query,
            List<EdgeNode> path,
            Object parameter
    ) {
        // ...
    }

    // 生成建表 DDL
    public static String createTables(
            DefKeySchema schema
    ) {
        // ...
    }

    // 生成外键 DDL
    public static String createForeignKeys(
            DefKeySchema schema
    ) {
        // ...
    }

    // 生成完整 DDL
    public static String ddl(DefKeySchema schema) {
        // ...
    }
}
```

---

## 12. 错误处理与校验

### 12.1 实体不存在

查询终点或起点不存在时，应抛出明确异常：

```text
找不到实体: user
```

### 12.2 关系路径不存在

当 BFS 无法从起点到达终点时：

```text
找不到从 t_user 到 t_permission 的关系路径
```

应同时输出：

- 起点；
- 终点；
- 当前图中的全部节点；
- 当前图中的全部外键边。

便于判断是表名不一致、外键未推导，还是确实缺少关系。

### 12.3 外键列无法匹配父表

例如：

```text
user_role->[user+]
```

但没有 `t_user` 实体，也没有任何字段声明或其他外键能够补全 `user`。此时应报：

```text
外键 user_id 引用的父实体 user 不存在
```

### 12.4 重复字段

重复字段当前采用去重并保留首次出现顺序。若后续需要严格模式，可增加：

```java
boolean strictDuplicate
```

重复字段时直接失败。

### 12.5 循环外键

循环外键本身不一定是错误，例如：

```text
A.b_id -> B.id
B.a_id -> A.id
```

但 DDL 不能在同一 `CREATE TABLE` 中按简单顺序创建。应统一采用：

1. 建表；
2. 加外键。

### 12.6 类型不兼容

当前默认：

```text
id / xxx_id -> BIGINT
其他字段     -> VARCHAR(255)
```

这只是原型推断。生产环境应支持显式类型：

```text
user(
  account:varchar(64),
  phone:varchar(32),
  birth:date,
  address:varchar(255)
)
```

---

## 13. 后续演进

### 13.1 显式字段类型

建议将字段声明从：

```text
user(account,phone,birth)
```

扩展为：

```text
user(
  account:varchar(64),
  phone:varchar(32),
  birth:date,
  address:varchar(255)
)
```

`protofks2defkeys()` 输出结构化字段：

```java
public record ColumnDef(
        String name,
        String type,
        boolean notNull,
        String defaultValue
) {}
```

### 13.2 索引

支持：

```text
user_role->[user+,role+];
index(user_role, user_id);
index(user_role, role_id);
unique(user, account);
```

生成：

```sql
CREATE INDEX idx_user_role_user_id
ON t_user_role(user_id);
```

### 13.3 级联规则

支持：

```text
user_role->[user+ ON DELETE CASCADE, role+];
```

生成：

```sql
FOREIGN KEY (user_id)
REFERENCES t_user(id)
ON DELETE CASCADE
```

### 13.4 复合主键与复合外键

当前版本默认：

- 单字段主键 `id`；
- 单字段外键 `${parent}_id`。

后续可扩展：

```text
order_item->[order+(order_id,order_no)];
```

### 13.5 多条件查询

当前 `user(id)->permission` 只支持一个过滤条件。后续可扩展：

```text
user(id=1,status=1)->permission
```

并返回参数化 SQL：

```java
public record SqlPlan(
        String sql,
        List<Object> parameters
) {}
```

### 13.6 权限与数据范围

DSL 只描述关系和查询路径，不负责：

- 当前用户是否有权访问某张表；
- 数据行级权限；
- 租户隔离；
- 审计字段自动填充；
- 事务和一致性。

这些能力应放在 `queryplan` 外层的权限、租户、审计和事务拦截层。

### 13.7 双向关系与导航

当前外键是物理指针。查询时通过无向图允许反向遍历。后续可以增加逻辑导航名：

```text
user.roles -> user_role
role.users -> user_role
```

但导航名只用于 DSL 可读性，不应改变物理外键事实。

---

## 14. 推荐代码分层

```text
ErDslHelper
├── protofks2defkeys()
├── parseQuery()
├── collectColumns()
├── inferEdges()
├── findPath()
├── buildSql()
├── createTables()
├── createForeignKeys()
└── ddl()

IRecord
├── 实体名
├── 字段列表
└── 可选外键元数据

DFrame
└── SQL 执行结果

queryplan
├── 解析查询 DSL
├── 获取 erdinfo
├── 推导关系图
├── 查找路径
├── 生成 SQL
└── 执行并返回 DFrame
```

职责边界：

| 组件 | 负责 | 不负责 |
|---|---|---|
| `protofks2defkeys` | 协议外键展开、默认字段、外键元数据 | SQL 执行、权限、事务 |
| `erd_parser` | 解析 `defkeys_erdesc` 为 `IRecord` | 路径搜索、SQL 生成 |
| `inferEdges` | 从字段或显式外键推导边 | 执行查询 |
| `findPath` | BFS 找最短路径 | 判断业务权限 |
| `buildSql` | 生成 JOIN 和 WHERE | 参数绑定、事务 |
| `ddl` | 生成建表和外键 DDL | 数据迁移、索引策略 |
| `queryplan` | 编排查询计划并返回 `DFrame` | 直接维护数据库连接 |

---

## 15. 最小可运行示例

```java
public static void main(String[] args) {
    String protoErdesc = """
            user_role->[user+,role+];
            role_permission->[role+,permission+];
            $ENTITY(id,name);
            user(account,word,phone,weixin,birth,address);
            permission(path,url,params)
            """;

    ErDslHelper.DefKeySchema schema =
            ErDslHelper.protofks2defkeys(protoErdesc);

    System.out.println("=== defkeys ===");
    System.out.println(schema.erdesc());

    System.out.println("=== DDL ===");
    System.out.println(ErDslHelper.ddl(schema));

    IRecord erdinfo = erd_parser.apply(schema.erdesc());

    DFrame result = queryplan
            .apply("user(id)->permission")
            .apply(erdinfo)
            .apply(1);

    System.out.println(result);
}
```

预期查询 SQL：

```sql
SELECT DISTINCT `permission`.*
FROM `t_user` `user`
JOIN `t_user_role` `userrole`
  ON `userrole`.`user_id` = `user`.`id`
JOIN `t_role` `role`
  ON `role`.`id` = `userrole`.`role_id`
JOIN `t_role_permission` `rolepermission`
  ON `rolepermission`.`role_id` = `role`.`id`
JOIN `t_permission` `permission`
  ON `permission`.`id` = `rolepermission`.`permission_id`
WHERE `user`.`id` = 1
```

---

## 16. 当前版本的明确边界

当前版本已经能够支持：

- 默认 `id,name`；
- 实体自定义字段；
- `${entity}_id` 外键命名；
- `+` 表示外键非空；
- 自动生成中间表字段；
- BFS 关系路径；
- 多跳 `JOIN`；
- 表名、别名和列名引用；
- 从同一份元数据生成 DDL。

当前版本尚未完整覆盖：

- 字段类型和默认值；
- 索引、唯一约束、检查约束；
- 级联删除和级联更新；
- 复合主键和复合外键；
- 多条件、参数化查询；
- 聚合、分页、排序；
- 多数据库方言；
- 数据迁移和版本化；
- 权限、租户和行级安全。

这些能力建议在不破坏当前 `protofks_erdesc -> defkeys_erdesc -> queryplan` 主链路的前提下，按字段类型、索引、参数化、复合键、方言的顺序逐步扩展。

> 
---
原始对话：
```
# 其实：这两个erdesc 是等价的，只要我们约定每个表都包含有id,name两列并且FK(外键)引用的模式是"${entity}_id"这种模式的字符串。然后实体"${entity}"对应的表是"t_${entity}"，user_role->[user+,role+]：对应就是 childTable 子表【user_role】 reference （符号"+"表示强引用，不加就是t_user_role没有对目标表的主键id的NOT NULL约束）parentTable 父表  【user,role】 。$ENTITY(id,name,create_time,creator,description)：表示给每个实体都赋予id,name列;t_user有自定义字段(account,password,phone,weixin,birth,address)：permission有path,url,params字段。
---
protofks_erdesc: # protocol foreign keys 约定键名与外键
：
user_role->[user+,role+];role_permission->[role+,permission+];
$ENTITY(id,name);
user(account,password,phone,weixin,birth,address);
permission(path,url,params)
<==>
defkeys_erdesc: # defined keys 明确定义键名与外键
t_user(id,name);
t_role(id,name);
t_user_role(id,name,user_id,role_id);
t_permission(id,name);
t_role_permission(id,name,role_id,permission_id);
---
有了上面的约定,我们就可以把protofks_erdesc转换成defkeys_erdesc，最后调用queryplan.
总之我们只要再写一个protofk2defkeys就可以了直接使用queryplan进行dsl检索了
```
 ``` java
@Test
public void bar() {
    final var itsmconf = REC("datafile", ItsmApps.ITSM_DATAFILE); // 流程处理部分
    final var itsmApps = new ItsmApps().initialize(itsmconf); // itsm应用集群初始化
    final var hrApp = itsmApps.getHrApp(); // 人力资源应用
    final var dfmof = (Function<String, DFrame>) name -> hrApp
            .sqldframe("select * from %s limit 5".formatted(name)); // 提取数据表
    final var erd_parser = (Function<String, IRecord>) erdesc -> { // ER图解释器
        final var pattern = Pattern.compile("\\s*([-_a-zA-Z0-9]+)\\s*(\\(\\s*([^)]*)\\s*\\))?\\s*");
        return Stream.of(erdesc.split("[\n;]+")).map(e -> Optional.ofNullable(pattern.matcher(e)).map(matcher -> //
        matcher.matches() ? rb("name,keys").get(nd(1, 3).fmap(matcher::group)) : null).orElse(null)) //
                .filter(Objects::nonNull).map(e -> e.add("data", dfmof.apply(e.str("name"))))
                // .map(e -> e.apply("data,keys", MyJson::toJson)) // 把data,key展开成成json
                .collect(IRecord.recclc(e -> Tuple2.of(e.str("name"), e))); // 归集(name,info)拼接成IRecord
    }; // ER图解释器
    final Function<String, Function<IRecord, Function<Integer, DFrame>>> queryplan = dsl -> erdinfo -> id -> {
        // dsl: "user(id)->permission" 表示根据用户id遍历erd查询permission数据集合。

        final var query = ErDslHelper.parseQuery(dsl);
        final var entityColumns = ErDslHelper.collectColumns(erdinfo);
        final var edges = ErDslHelper.inferEdges(entityColumns);
        final var startEntity = ErDslHelper.tableName(query.startEntity());
        final var endEntity = ErDslHelper.tableName(query.endEntity());
        final var path = ErDslHelper.findPath(startEntity, endEntity, edges);
        if (path == null) {
            throw new IllegalStateException("找不到从 " + startEntity + " 到 " + endEntity + " 的关系路径");
        }
        final var sql = ErDslHelper.buildSql(query, path, id);

        println("-".repeat(100));
        println("sql", sql);

        return hrApp.sqldframe(sql);
    };
    // queryplan dsl指示遍历ERD检索目标信息
    final var erdesc = """
            t_user(id,name);
            t_role(id,name);
            t_user_role(id,name,user_id,role_id);
            t_permission(id,name);
            t_role_permission(id,name,role_id,permission_id);
            """; // ER图关系描述
    final var erdinfo = erd_parser.apply(erdesc); // 提取ER图信息

    println("erdinfo", erdinfo);
    println("queryplan:permission(user_id)", queryplan.apply("user(id)->permission").apply(erdinfo).apply(1));
    println("queryplan:role(user_id)", queryplan.apply("user(id)->role").apply(erdinfo).apply(1));
}
 ```
