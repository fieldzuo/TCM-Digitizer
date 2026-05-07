package com.tcm.indexing.service;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class AutoAnnotationService {

    private static final Pattern CJK_TOKEN = Pattern.compile("[\\u4e00-\\u9fff]{2,8}");
    private static final Set<String> STOP_WORDS = Set.of("中医", "古籍", "内容", "页面", "当前", "系统", "处理", "进行", "可以", "以及", "其中");

    public Map<String, Object> autoAnnotate(String text) {
        List<Map<String, Object>> annotations = new ArrayList<>();
        if (text == null || text.isBlank()) {
            Map<String, Object> empty = new HashMap<>();
            empty.put("annotations", annotations);
            empty.put("count", 0);
            return empty;
        }

        Matcher matcher = CJK_TOKEN.matcher(text);
        Set<String> seen = new HashSet<>();
        while (matcher.find() && annotations.size() < 20) {
            String token = matcher.group();
            if (STOP_WORDS.contains(token) || containsFunctionWord(token) || seen.contains(token)) {
                continue;
            }

            String label = classify(token);
            if (label == null) {
                continue;
            }

            Map<String, Object> ann = new HashMap<>();
            ann.put("entity", token);
            ann.put("label", label);
            ann.put("start_offset", matcher.start());
            ann.put("end_offset", matcher.end());
            annotations.add(ann);
            seen.add(token);
        }

        Map<String, Object> data = new HashMap<>();
        data.put("annotations", annotations);
        data.put("count", annotations.size());
        return data;
    }

    private String classify(String token) {
        if (token.endsWith("汤") || token.endsWith("散") || token.endsWith("丸") || token.endsWith("饮") || token.endsWith("方") || token.endsWith("丹") || token.endsWith("膏") || token.endsWith("剂")) {
            return "方剂";
        }
        if (token.contains("病") || token.contains("证") || token.contains("症") || token.contains("痛") || token.contains("热") || token.contains("寒") || token.contains("痹") || token.contains("咳") || token.contains("痢") || token.contains("泻") || token.contains("瘟")) {
            return "病证";
        }
        if (token.endsWith("草") || token.endsWith("根") || token.endsWith("皮") || token.endsWith("仁") || token.endsWith("花") || token.endsWith("叶") || token.endsWith("藤") || token.endsWith("参") || token.endsWith("芪") || token.endsWith("术") || token.endsWith("苓") || token.endsWith("芍") || token.endsWith("归") || token.endsWith("姜") || token.endsWith("桂") || token.endsWith("芎")) {
            return "药材";
        }
        if (token.length() >= 2 && token.length() <= 6) {
            return "术语";
        }
        return null;
    }

    private boolean containsFunctionWord(String token) {
        return token.contains("之") || token.contains("其") || token.contains("而") || token.contains("于") || token.contains("者") || token.contains("也") || token.contains("则") || token.contains("以");
    }
}