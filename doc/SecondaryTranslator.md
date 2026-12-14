# 副翻译器独立部署

在已启用的标准副翻译器配置中添加 `algebra` 列表，部署当前方案时就会编译该副词库及其 Prism，不需要额外创建辅助方案。

```yaml
engine:
  translators:
    - script_translator
    - table_translator@en

translator:
  dictionary: pinyin_simp
  prism: double_pinyin

# 主翻译器继续使用 speller/algebra 定义规则。
speller:
  algebra:
    # 此处放主方案的双拼规则。

en:
  dictionary: english
  prism: english_custom
  algebra: []  # 独立部署；空列表表示词库原始编码直接映射
```

副翻译器需要转换编码时，在自己的节点中填写规则，例如：

```yaml
en:
  dictionary: english
  prism: english_lowercase
  algebra:
    - xlit/ABCDEFGHIJKLMNOPQRSTUVWXYZ/abcdefghijklmnopqrstuvwxyz/
```

## 配置规则

- 支持 `table_translator@名称`、`script_translator@名称` 和 `reverse_lookup_translator@名称`。不带名称的 `reverse_lookup_translator` 使用 `reverse_lookup` 节点。
- 只有出现在 `engine/translators` 中的标准副翻译器才会参与扫描。同一个配置节点只处理一次。
- `algebra` 必须是列表；空列表也会触发独立部署，且不会继承主方案的 `speller/algebra`。
- 未声明 `algebra` 时保持原有资源引用方式，不会自动部署副词库。
- `dictionary` 为空或未配置时不编译静态词库，兼容只使用 `user_dict` 的配置。
- `prism` 未配置时仍默认采用 `dictionary` 的名称。相同名称共用资源，规则不同应指定不同的 Prism 名称，由方案作者避免冲突。
- 沿用现有词库和方案校验机制，资源有效且校验一致时复用；词库或方案配置变化后按原有机制判断重建。
- 扫描使用应用继承、补丁后的方案配置。Lua 等自定义翻译器不在自动部署范围内。

这是本工程的部署扩展。原版 Rime 不会根据副翻译器下的 `algebra` 自动编译资源；需要跨客户端使用时，仍应提供辅助方案等原有部署方式。
