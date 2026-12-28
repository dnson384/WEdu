package com.wedu.exam_creation.exporter.dto.request;

import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ImageCacheData {
    private Map<String, String> questions;
    private Map<String, String> options;
}
