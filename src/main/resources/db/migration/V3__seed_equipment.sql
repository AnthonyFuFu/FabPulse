-- 示範用的虛構設備，代碼與 simulator 的設定一致
INSERT INTO equipment (equipment_code, name, line_id, location) VALUES
    ('LITHO-01', '曝光機 1 號', 'LINE-01', 'A 區'),
    ('ETCH-01',  '蝕刻機 1 號', 'LINE-01', 'A 區'),
    ('CVD-01',   '化學氣相沉積機 1 號', 'LINE-01', 'B 區'),
    ('CMP-01',   '化學機械研磨機 1 號', 'LINE-01', 'B 區'),
    ('LITHO-02', '曝光機 2 號', 'LINE-02', 'C 區'),
    ('ETCH-02',  '蝕刻機 2 號', 'LINE-02', 'C 區'),
    ('PVD-01',   '物理氣相沉積機 1 號', 'LINE-02', 'D 區'),
    ('IMP-01',   '離子植入機 1 號', 'LINE-02', 'D 區');
