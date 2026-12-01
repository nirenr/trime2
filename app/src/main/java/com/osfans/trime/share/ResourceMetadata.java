/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.osfans.trime.share;

import com.androlua.LuaLexer;
import com.androlua.LuaTokenTypes;
import com.osfans.trime.editor.SchemaDocument;
import com.osfans.trime.share.ResourceArchive.Type;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 资源详情的静态元数据读取器。浏览导入资源时绝不执行其中的 Lua。 */
final class ResourceMetadata {
    private static final int MAX_LUA_BYTES = 1024 * 1024;
    private static final int MAX_TOKENS = 100_000;
    private static final String PATCH_HASH = "-- Trime editor base-sha256: ";
    private static final String MANAGED_PATCH = "-- Trime editor: managed sidecar; final differences from base";
    private static final String[] FIELDS = {"name", "author", "version", "description", "comment", "desc"};

    private ResourceMetadata() { }

    static List<String> details(ResourceCatalog.Item item) {
        try {
            return details(item.type, item.name, item.group, item.location());
        } catch (IOException | RuntimeException ignored) {
            return Collections.singletonList("无法读取资源元数据");
        }
    }

    /** 从已校验、解压的文件索引读取导入预览；不访问安装目标，也不运行脚本。 */
    static List<String> importDetails(Type type, String name, Map<String, File> files) {
        List<String> result = new ArrayList<>();
        if (type == Type.THEME || type == Type.LUA_RESOURCE) {
            File main = files.get("main.lua");
            if (main != null) result.addAll(details(Type.THEME, name, null, main.getParentFile()));
        } else if (type == Type.SCHEMA || type == Type.GROUP) {
            List<String> ids = type == Type.SCHEMA
                    ? Collections.singletonList(name) : ResourceArchive.schemaIds(files);
            // 方案组可能包含数千个方案，限制确认界面的预览数量，避免过大的文本布局。
            int limit = Math.min(ids.size(), 20);
            for (int i = 0; i < limit; i++) {
                String id = ids.get(i);
                File schema = files.get(id + ".schema.yaml");
                if (schema == null) continue;
                if (type == Type.GROUP) result.add("方案 " + (i + 1) + " / " + ids.size());
                result.addAll(details(Type.SCHEMA, id, null, schema));
                if (i + 1 < limit) result.add("");
            }
            if (ids.size() > limit) result.add("其余 " + (ids.size() - limit) + " 个方案可在导入后查看详情。");
        }
        // 限制来自不可信资源包的长文本；不修改原文件内容。
        for (int i = 0; i < result.size(); i++) {
            String line = result.get(i);
            if (line.length() > 2048) result.set(i, line.substring(0, 2048) + "…（预览截断）");
        }
        return Collections.unmodifiableList(result);
    }

    private static List<String> details(Type type, String name, String group, File location) {
        List<String> details = new ArrayList<>();
        if (type != Type.SCHEMA && type != Type.THEME && type != Type.STYLE) return details;
        Map<String, String> values = new LinkedHashMap<>();
        boolean patchIgnored = false;
        try {
            if (type == Type.SCHEMA) {
                File patch = ResourceArchive.child(location.getParentFile(), name + ".custom.yaml");
                values = SchemaDocument.readMetadata(location, patch);
            } else {
                String base = readLua(ResourceArchive.child(location, "main.lua"));
                readLuaFields(base, false, values);
                String patch = readLua(ResourceArchive.child(location, "main.custom.lua"));
                if (!patch.isEmpty()) {
                    if (matchesBase(base, patch)) readLuaFields(patch, true, values);
                    else patchIgnored = true;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // 元数据无法识别时仍允许查看实际文件，不因复杂配置而关闭详情页。
        }
        details.add("名称：" + valueOr(values, "name", name + "（未声明或无法静态识别，显示 ID）"));
        details.add((type == Type.SCHEMA ? "方案 ID：" : "目录 ID：") + name);
        if (type == Type.SCHEMA && values.containsKey("schema_id")
                && !name.equals(values.get("schema_id"))) {
            details.add("源码声明的方案 ID：" + values.get("schema_id"));
        }
        if (type == Type.STYLE) details.add("所属主题：" + group);
        details.add("作者：" + valueOr(values, "author", "未声明或无法静态识别"));
        details.add("版本：" + valueOr(values, "version", "未声明或无法静态识别"));
        String description = valueOr(values, "description", valueOr(values, "desc", valueOr(values, "comment", "未声明或无法静态识别")));
        details.add("说明：\n" + description);
        details.add(patchIgnored ? "原始 Lua 文件已变化，未读取不匹配的补丁。"
                : "以上为源码及可静态识别的补丁声明；动态计算、继承或部署后的值可能不同。");
        return details;
    }

    private static String valueOr(Map<String, String> values, String field, String fallback) {
        String value = values.get(field);
        return value == null || value.trim().isEmpty() ? fallback : value;
    }

    private static String readLua(File file) throws IOException {
        if (!file.isFile() || file.length() > MAX_LUA_BYTES) return "";
        try (FileInputStream input = new FileInputStream(file);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
                if (output.size() + n > MAX_LUA_BYTES) return "";
                output.write(buffer, 0, n);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** 与 LuaPatchManager 的原文件校验一致；只检查摘要，不执行补丁。 */
    private static boolean matchesBase(String base, String patch) {
        if (!patch.startsWith(PATCH_HASH)) return true;
        int end = patch.indexOf('\n');
        String expected = patch.substring(PATCH_HASH.length(), end < 0 ? patch.length() : end).trim();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(base.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) hex.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
            return expected.equals(hex.toString());
        } catch (NoSuchAlgorithmException e) {
            return false;
        }
    }

    private static final class Token {
        final LuaTokenTypes type;
        final String text;
        final int start, end;

        Token(LuaTokenTypes type, String text, int start) {
            this.type = type;
            this.text = text;
            this.start = start;
            this.end = start + text.length();
        }
    }

    private static List<Token> tokens(String source) throws IOException {
        List<Token> tokens = new ArrayList<>();
        LuaLexer lexer = new LuaLexer(source);
        LuaTokenTypes type;
        while ((type = lexer.advance()) != null) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("操作已取消");
            switch (type) {
                case WHITE_SPACE: case NEW_LINE: case SHORT_COMMENT: case BLOCK_COMMENT:
                case DOC_COMMENT: case SHEBANG: case SHEBANG_CONTENT:
                    continue;
                default:
                    if (tokens.size() >= MAX_TOKENS) throw new IOException("Lua 配置过大");
                    tokens.add(new Token(type, lexer.yytext(), lexer.yychar()));
            }
        }
        return tokens;
    }

    private static boolean is(List<Token> tokens, int i, LuaTokenTypes type) {
        return i >= 0 && i < tokens.size() && tokens.get(i).type == type;
    }

    private static boolean isName(List<Token> tokens, int i, String name) {
        return is(tokens, i, LuaTokenTypes.NAME) && name.equals(tokens.get(i).text);
    }

    private static boolean field(String name) {
        for (String field : FIELDS) if (field.equals(name)) return true;
        return false;
    }

    private static boolean newStatement(String source, List<Token> tokens, int i) {
        if (i == 0 || i == tokens.size()) return true;
        Token previous = tokens.get(i - 1), next = tokens.get(i);
        if (previous.type == LuaTokenTypes.SEMI || next.type == LuaTokenTypes.SEMI) return true;
        // 排除跨行的 local 声明、成员赋值及多变量赋值。
        switch (previous.type) {
            case LOCAL: case COMMA: case DOT: case COLON: case ASSIGN: return false;
            default: break;
        }
        return previous.end <= next.start && source.substring(previous.end, next.start).contains("\n");
    }

    private static boolean endsValue(String source, List<Token> tokens, int i) {
        if (i == tokens.size()) return true;
        // 字符串连接、算术、调用等动态表达式不能被误当作单个字面量。
        switch (tokens.get(i).type) {
            case NAME: case LOCAL: case FUNCTION: case IF: case FOR: case WHILE: case REPEAT:
            case DO: case RETURN: case SEMI:
                return newStatement(source, tokens, i);
            default: return false;
        }
    }

    private static final class Value {
        final String text;
        final int next;
        Value(String text, int next) { this.text = text; this.next = next; }
    }

    private static Value literal(List<Token> tokens, int i) {
        if (i >= tokens.size()) return null;
        Token token = tokens.get(i);
        switch (token.type) {
            case STRING: case LONG_STRING:
                String text = decodeString(token.text);
                return text == null ? null : new Value(text, i + 1);
            case NUMBER: return new Value(token.text, i + 1);
            case NIL: return new Value(null, i + 1);
            case LCURLY:
                // 作者也可能用字符串数组声明；不解析含表达式的任意 Lua 表。
                List<String> values = new ArrayList<>();
                int j = i + 1;
                while (j < tokens.size() && !is(tokens, j, LuaTokenTypes.RCURLY)) {
                    if (!is(tokens, j, LuaTokenTypes.STRING) && !is(tokens, j, LuaTokenTypes.LONG_STRING)) return null;
                    String value = decodeString(tokens.get(j++).text);
                    if (value == null) return null;
                    values.add(value);
                    if (is(tokens, j, LuaTokenTypes.COMMA) || is(tokens, j, LuaTokenTypes.SEMI)) j++;
                    else if (!is(tokens, j, LuaTokenTypes.RCURLY)) return null;
                }
                return is(tokens, j, LuaTokenTypes.RCURLY) ? new Value(String.join("\n", values), j + 1) : null;
            default: return null;
        }
    }

    private static void put(Map<String, String> fields, String key, Value value) {
        if (value == null || value.text == null || value.text.trim().isEmpty()) fields.remove(key);
        else fields.put(key, value.text.trim());
    }

    /** 仅识别顶层字面量赋值及编辑器生成的 root 元数据写入；不会读取函数内的同名变量。 */
    static void readLuaFields(String source, boolean patch, Map<String, String> fields) throws IOException {
        if (source.startsWith("\ufeff")) source = source.substring(1);
        List<Token> tokens = tokens(source);
        boolean managed = patch && source.contains(MANAGED_PATCH);
        int blocks = 0, brackets = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            if (blocks == 0 && brackets == 0 && newStatement(source, tokens, i)) {
                if (token.type == LuaTokenTypes.NAME && field(token.text)
                        && is(tokens, i + 1, LuaTokenTypes.ASSIGN)) {
                    Value value = literal(tokens, i + 2);
                    put(fields, token.text, value != null && endsValue(source, tokens, value.next) ? value : null);
                } else if (managed && isName(tokens, i, "rawset") && is(tokens, i + 1, LuaTokenTypes.LPAREN)
                        && isName(tokens, i + 2, "root") && is(tokens, i + 3, LuaTokenTypes.COMMA)
                        && is(tokens, i + 4, LuaTokenTypes.STRING) && is(tokens, i + 5, LuaTokenTypes.COMMA)) {
                    String key = decodeString(tokens.get(i + 4).text);
                    if (field(key)) {
                        Value value = literal(tokens, i + 6);
                        put(fields, key, value != null && is(tokens, value.next, LuaTokenTypes.RPAREN) ? value : null);
                    }
                }
            }
            switch (token.type) {
                case FUNCTION: case IF: case DO: case REPEAT: blocks++; break;
                case END: case UNTIL: blocks = Math.max(0, blocks - 1); break;
                case LCURLY: case LPAREN: case LBRACK: brackets++; break;
                case RCURLY: case RPAREN: case RBRACK: brackets = Math.max(0, brackets - 1); break;
                default: break;
            }
        }
    }

    /** Lua 常用字符串转义；无法识别的转义返回空，不执行表达式来求值。 */
    private static String decodeString(String text) {
        if (text.length() < 2) return null;
        char quote = text.charAt(0);
        if (quote == '[') {
            int open = text.indexOf('[', 1);
            if (open < 0) return null;
            String close = "]" + text.substring(1, open) + "]";
            if (!text.endsWith(close) || text.length() < open + 1 + close.length()) return null;
            String value = text.substring(open + 1, text.length() - close.length());
            if (value.startsWith("\r\n")) return value.substring(2);
            if (value.startsWith("\n") || value.startsWith("\r")) return value.substring(1);
            return value;
        }
        if ((quote != '\'' && quote != '"') || text.charAt(text.length() - 1) != quote) return null;
        StringBuilder result = new StringBuilder();
        for (int i = 1; i < text.length() - 1; i++) {
            char c = text.charAt(i);
            if (c != '\\') { result.append(c); continue; }
            if (++i >= text.length() - 1) return null;
            c = text.charAt(i);
            switch (c) {
                case 'n': result.append('\n'); break;
                case 'r': result.append('\r'); break;
                case 't': result.append('\t'); break;
                case '\n': result.append('\n'); break;
                case '\r':
                    if (i + 1 < text.length() - 1 && text.charAt(i + 1) == '\n') i++;
                    result.append('\n'); break;
                case '\\': case '\'': case '"': result.append(c); break;
                default:
                    // 生成的补丁用三位十进制转义表示控制字符。
                    if (c < '0' || c > '9') return null;
                    int number = c - '0';
                    for (int j = 0; j < 2 && i + 1 < text.length() - 1; j++) {
                        char digit = text.charAt(i + 1);
                        if (digit < '0' || digit > '9') break;
                        number = number * 10 + digit - '0';
                        i++;
                    }
                    if (number > 127) return null; // 不猜测跨字节 UTF-8 转义。
                    result.append((char) number);
            }
        }
        return result.toString();
    }
}
