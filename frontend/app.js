import { createApp } from 'vue/dist/vue.esm-bundler.js';
import ElementPlus, { ElMessage, ElMessageBox, ElNotification } from 'element-plus';
import axios from 'axios';

// 前端应用代码

axios.interceptors.response.use((response) => {
    const body = response?.data;
    if (
        body &&
        typeof body === 'object' &&
        body.data &&
        typeof body.data === 'object' &&
        !Array.isArray(body.data)
    ) {
        response.data = { ...body.data, ...body };
    }
    return response;
});

// API基础URL
const API_BASE_URL = (() => {
    if (window.API_BASE_URL) return window.API_BASE_URL;
    try {
        const { protocol, hostname, port } = window.location || {};
        if (!hostname) return 'http://localhost:6008/api';
        const scheme = protocol === 'https:' ? 'https' : 'http';
        
        // AutoDL 端口转发：前端 u19199 -> 后端 u219199 (加个2)
        if (hostname.includes('.gpuhub.com')) {
            // AutoDL 模式：前端 6006 映射到 u19199，后端 6008 映射到 u219199
            const backendHost = hostname.replace(/^u(\d+)-/, 'u2$1-');
            return `${scheme}://${backendHost}:${port}/api`;
        }
        
        // 本地或直接 IP 访问：前端 6006，后端 6008
        return `${scheme}://${hostname}:6008/api`;
    } catch (e) {
        return 'http://localhost:6008/api';
    }
})();

const app = createApp({
    data() {
        return {
            // 书目相关
            books: [],
            currentBookId: null,
            currentBook: null,  // 当前选中的书籍详情
            searchKeyword: '',
            createBookDialogVisible: false,
            newBook: {
                title: '',
                category: '',
                author: '',
                dynasty: '',
                description: ''
            },
            
            // 章节相关
            chapters: [],
            currentChapter: null,
            createChapterDialogVisible: false,
            newChapter: {
                title: '',
                level: 1,
                content: ''
            },
            treeProps: {
                children: 'children',
                label: 'title'
            },
            
            // 关键词相关
            leftBookVolumes: {}, // { [bookId]: [ {id,title} ] }
            leftBookVolumesLoading: {}, // { [bookId]: boolean }
            keywords: [],
            keywordTab: 'all',
            newKeyword: {
                keyword: '',
                type: '病证'
            },
            
            // 标注相关
            selectedText: '',
            annotations: [],
            
            // OCR相关
            uploadUrl: `${API_BASE_URL}/ocr/upload`,
            apiBaseUrl: API_BASE_URL,
            ocrResult: null,
            formatStyle: 'traditional',  // 默认使用传统标点
            batchProgress: {
                show: false,
                percent: 0,
                status: '',
                message: ''
            },
            reprocessLoading: false,
            ocrProcessing: false,  // 一键OCR处理状态
            ocrStatus: 'idle', // idle, processing, success, failed
            scanningPages: false,
            batchOcrProgress: { show: false, message: '', percent: 0 },
            batchOcrLoading: false,
            batchAnnotateLoading: false,
            ocrOnlyEmpty: true, // 仅处理未OCR页面
            kwOnlyEmpty: true,  // 仅处理未标注关键词的页面

            // 三步自动化处理管线
            pipelineProgress: {
                show: false,
                currentStep: 0,
                totalSteps: 3,
                percent: 0,
                status: '',
                message: '',
                details: []
            },
            pipelineRunning: false,

            // 页列表/分页
            pageDialogVisible: false,
            pageSearch: '',
            pageList: [],
            pageScopeNodeId: null, // 当从左侧选择某个卷时，仅显示该卷下的页
            pageCurrent: 1,
            pageSize: 20,
            pageListLoading: false,
            ocrProcessingId: null,

            // 右侧目录限定展示：当从左侧点某卷时，仅显示该卷
            rightScopeVolumeId: null,

            // 界面状态
            activeTab: 'catalog',
            renderKey: 0,
            annotationPollTimer: null,
            
            // 系统配置状态
            configStatus: {
                loaded: false,
                arkApiKeySet: false,
                arkModel: '',
                ocrProvider: '',
                punctuatorEnabled: false
            },
            
            // 批量移动相关
            selectedPages: [],
            moveDialogVisible: false,
            moveTargetNode: null
        };
    },
    
    computed: {
        // 页列表筛选和分页
        filteredPages() {
            const kw = (this.pageSearch || '').trim();
            if (!kw) return this.pageList;
            return this.pageList.filter(p =>
                (p.title && p.title.includes(kw)) || String(p.order_num || '').includes(kw)
            );
        },
        pagedPages() {
            const start = (this.pageCurrent - 1) * this.pageSize;
            return this.filteredPages.slice(start, start + this.pageSize);
        },
        filteredBooks() {
            if (!this.searchKeyword) {
                return this.books;
            }
            return this.books.filter(book =>
                (book.title && book.title.toLowerCase().includes(this.searchKeyword.toLowerCase())) ||
                (book.author && book.author.toLowerCase().includes(this.searchKeyword.toLowerCase()))
            );
        },
        sideBooks() {
            // 仅用于左侧菜单展示顶层“书”，排除明显像“卷名”的条目（如 01/02/03/上/下/中/一/二...）
            const volLike = /^(?:0?\d{1,3}|[一二三四五六七八九十百千上中下甲乙丙丁甲乙丙丁戊己庚辛壬癸]+)$/;
            return (this.filteredBooks || []).filter(b => {
                const t = (b.title || '').trim();
                return t && !volLike.test(t);
            });
        },
        scopedChapters() {
            // 右侧目录树按 left 选择的卷进行限定
            const volId = this.rightScopeVolumeId;
            if (!volId) return this.chapters;
            const findById = (nodes, id) => {
                if (!nodes) return null;
                for (const n of nodes) {
                    if (n.id === id) return n;
                    const f = findById(n.children || [], id);
                    if (f) return f;
                }
                return null;
            };
            const node = findById(this.chapters, volId);
            return node ? [node] : this.chapters;
        },
        groupedBooks() {
            const books = this.filteredBooks;
            const groups = new Map();
            const singles = [];

            const regex = /^(.*?)(\s|-|_)(\d+)$/;

            for (const book of books) {
                const match = book.title.match(regex);
                if (match && match[1] && match[1].trim()) {
                    const groupName = match[1].trim();
                    if (!groups.has(groupName)) {
                        groups.set(groupName, []);
                    }
                    groups.get(groupName).push(book);
                } else {
                    singles.push(book);
                }
            }

            const result = [];
            for (const [groupName, bookItems] of groups.entries()) {
                if (bookItems.length > 1) {
                    result.push({
                        isGroup: true,
                        title: groupName,
                        books: bookItems.sort((a, b) => a.title.localeCompare(b.title, undefined, { numeric: true }))
                    });
                } else {
                    singles.push(...bookItems);
                }
            }

            const finalSingles = singles.map(book => ({ ...book, isGroup: false }));

            return [
                ...result.sort((a, b) => a.title.localeCompare(b.title)),
                ...finalSingles.sort((a, b) => a.title.localeCompare(b.title))
            ];
        },


        
        formattedContent() {
            if (!this.currentChapter) {
                return '';
            }

            // 优先使用简体内容（带标点），没有则回退到原始内容
            let baseText = this.currentChapter.simplified_content || this.currentChapter.content || '';

            // 测试：验证文件是否真的保存了（不点Keep也会保存）
            console.log('[测试] formattedContent 被调用，标注数量:', this.annotations?.length || 0);

            // 如果没有标注，直接返回格式化的文本（基于简体优先）
            if (!this.annotations || this.annotations.length === 0) {
                return baseText.replace(/\n/g, '<br>');
            }

            // 按位置排序标注（从后往前，避免位置偏移）
            const sortedAnnotations = [...this.annotations].sort((a, b) => {
                const aStart = a.position?.start || 0;
                const bStart = b.position?.start || 0;
                return bStart - aStart;
            });

            // 优先使用简体内容，如果没有则使用原始内容
            let content = baseText;

            // 为每个标注添加高亮标记
            for (const ann of sortedAnnotations) {
                if (!ann.position || ann.position.start === undefined || ann.position.end === undefined) {
                    continue;
                }

                const start = ann.position.start;
                const end = ann.position.end;

                // 确保位置有效
                if (start < 0 || end > content.length || start >= end) {
                    continue;
                }

                const text = content.substring(start, end);

                // 根据类型选择样式类
                let className = 'annotation-term';
                if (ann.type === '病症' || ann.type === '疾病' || ann.type === '症状') {
                    className = 'annotation-disease';
                } else if (ann.type === '方剂') {
                    className = 'annotation-formula';
                } else if (ann.type === '药材' || ann.type === '药品') {
                    className = 'annotation-herb';
                }

                // 替换为带标注的HTML
                const annotatedText = `<span class="${className}" title="${ann.type}: ${text}">${text}</span>`;
                content = content.substring(0, start) + annotatedText + content.substring(end);
            }

            return content.replace(/\n/g, '<br>');
        },
        
        simplifiedContentText() {
            if (!this.currentChapter) return '';
            // 只返回纯文本，不包含任何HTML标签
            return this.currentChapter.simplified_content || this.currentChapter.content || '';
        },
        
        imageSrc() {
            if (!this.currentChapter || !this.currentChapter.image_url) return '';
            // 去掉apiBaseUrl结尾的 /api 或 /api/
            const base = this.apiBaseUrl.replace(/\/api\/?$/, '');
            return `${base}${this.currentChapter.image_url}`;
        },
        currentBookDisplayDescription() {
            // 当前书的展示路径：当限定到某卷时，显示 书路径/卷名
            const base = this.currentBook?.description || '';
            if (!this.rightScopeVolumeId) return base;
            // 找卷标题
            let volTitle = '';
            const vols = this.leftBookVolumes?.[this.currentBookId] || [];
            const hit = vols.find(v => v.id === this.rightScopeVolumeId);
            if (hit) volTitle = hit.title;
            if (!volTitle) {
                // 兜底：从章节树里找
                const findById = (nodes, id) => {
                    if (!nodes) return null;
                    for (const n of nodes) {
                        if (n.id === id) return n;
                        const f = findById(n.children || [], id);
                        if (f) return f;
                    }
                    return null;
                };
                const node = findById(this.chapters, this.rightScopeVolumeId);
                if (node) volTitle = node.title;
            }
            return volTitle ? `${base.replace(/\/$/, '')}/${volTitle}` : base;
        }
    },
    
    methods: {
        async createSubNode(data) {
            // 在当前节点下创建子节点
            try {
                let nextLevel = data.level + 1;
                // 根据层级动态命名
                let levelName = '子目录';
                if (nextLevel === 2) levelName = '章';
                else if (nextLevel === 3) levelName = '节';
                else if (nextLevel === 4) levelName = '目';
                
                // 询问用户是要创建目录还是页
                // 简化交互：默认创建目录（标题节点），如果需要创建页，通常是上传图片或批量导入
                // 这里我们统一视为“章节/目录节点”，只有当它包含图片时才被视为“页”
                
                const { value } = await ElMessageBox.prompt(`请输入${levelName}标题`, `新建${levelName}`, {
                    confirmButtonText: '创建',
                    cancelButtonText: '取消',
                    inputValue: ''
                });
                
                const title = (value || '').trim();
                if (!title) return;
                
                const resp = await axios.post(`${API_BASE_URL}/chapters`, {
                    book_id: this.currentBookId,
                    parent_id: data.id,
                    title,
                    level: nextLevel
                });
                
                if (resp.data && resp.data.success) {
                    ElMessage.success('创建成功');
                    await this.loadChapters();
                } else {
                    ElMessage.error(resp.data?.message || '创建失败');
                }
            } catch (e) {
                if (e !== 'cancel') {
                    console.error(e);
                    ElMessage.error('创建失败');
                }
            }
        },

        // ==================== 批量移动相关 ====================
        handlePageSelectionChange(val) {
            this.selectedPages = val;
        },
        
        openBatchMoveDialog() {
            if (this.selectedPages.length === 0) return;
            this.moveTargetNode = null;
            this.moveDialogVisible = true;
        },
        
        handleMoveTargetClick(data) {
            // 现在允许移动到任意节点，只要逻辑上合理（不做严格的层级限制，因为层级已经动态化了）
            // 唯一限制：不能移动到纯粹的“图片页”下（如果那是末端节点）
            // 但在我们的新逻辑里，即使是页节点也可以作为父节点（虽然不推荐）
            // 这里简单处理：所有节点都可选
            this.moveTargetNode = data;
        },
        
        async confirmBatchMove() {
            if (!this.moveTargetNode) return;
            
            try {
                const chapterIds = this.selectedPages.map(p => p.id);
                const resp = await axios.post(`${API_BASE_URL}/chapters/batch-move`, {
                    chapter_ids: chapterIds,
                    target_parent_id: this.moveTargetNode.id
                });
                
                if (resp.data && resp.data.success) {
                    ElMessage.success(`成功移动 ${chapterIds.length} 个页面`);
                    this.moveDialogVisible = false;
                    this.selectedPages = []; // 清空选中
                    
                    // 刷新数据
                    await this.loadChapters();
                    await this.refreshPageList();
                } else {
                    ElMessage.error(resp.data?.message || '移动失败');
                }
            } catch (e) {
                console.error(e);
                ElMessage.error('移动失败');
            }
        },

        // ============== 拖拽/重命名/删除/页序号 目录节点 ==============
        getPageIndex(node) {
            try {
                if (!node) return 1;
                const parent = node.parent;
                if (!parent || !parent.childNodes) return 1;
                const pages = parent.childNodes.map(n => n.data).filter(d => d && d.level === 3);
                const idx = pages.findIndex(d => d.id === node.data.id);
                return idx >= 0 ? idx + 1 : 1;
            } catch (e) {
                return 1;
            }
        },
        startAnnotationPolling() {
            try { if (this.annotationPollTimer) { clearInterval(this.annotationPollTimer); this.annotationPollTimer = null; } } catch(e) {}
            this.annotationPollTimer = setInterval(async () => {
                try {
                    if (this.activeTab === 'text' && this.currentChapter && this.currentChapter.id) {
                        await this.loadAnnotations(this.currentChapter.id);
                    }
                } catch (e) {}
            }, 5000);  // 从2秒改为5秒，减少日志刷屏
        },
        stopAnnotationPolling() {
            try { if (this.annotationPollTimer) { clearInterval(this.annotationPollTimer); this.annotationPollTimer = null; } } catch(e) {}
        },
        // ============== 拖拽/重命名/删除 目录节点 ==============
        allowDrop(draggingNode, dropNode, type) {
            // 自由移动策略：
            // 1. 允许插入到任何节点内部 (inner)，除了被当作"纯图片页"的节点（虽然逻辑上允许，但UI上可能怪异）
            // 2. 允许在任何节点前后排序 (prev, next)
            // 3. 自身不能放入自身（Element UI Tree 自带检查）
            
            // 如果目标是纯图片页，通常不建议往里放东西，但为了灵活性，我们允许。
            // 唯一限制：根节点之上不能有兄弟（level=1的prev/next可能受限，视需求而定）
            
            return true; 
        },
        async handleDrop(draggingNode, dropNode, dropType, ev) {
            try {
                const drag = draggingNode.data;
                const target = dropNode.data;
                if (!drag || !target) return;
                
                console.log(`[Drag] 拖拽 ${drag.title}(${drag.id}) -> ${target.title}(${target.id}), 类型: ${dropType}`);

                let newParentId = null;
                
                if (dropType === 'inner') {
                    // 放入目标内部 -> 父节点就是目标节点
                    newParentId = target.id;
                } else {
                    // 放在目标前后 -> 与目标同级 -> 父节点是目标的父节点
                    // Element Plus Tree: node.parent 引用父级 node
                    // 如果目标是顶层节点(level 1)，node.parent.level === 0 (root)
                    // 此时 newParentId 应该为 null
                    if (dropNode.parent && dropNode.parent.level > 0) {
                        newParentId = dropNode.parent.data.id;
                    } else {
                        newParentId = null;
                    }
                }
                
                console.log(`[Drag] 计算出的新 ParentID: ${newParentId}`);

                // 调用后端移动接口
                await axios.put(`${API_BASE_URL}/chapters/${drag.id}`, { parent_id: newParentId });
                
                ElMessage.success('移动成功');
                // 必须重新加载，否则树结构的数据与后端不一致（尤其是 ID 引用）
                // 且如果不刷新，后续操作可能会出错
                await this.loadChapters(); 
            } catch (e) {
                console.error('[Drag Error]', e);
                ElMessage.error('移动失败');
                // 失败回滚视图
                await this.loadChapters();
            }
        },
        async renameNode(data) {
            try {
                const { value } = await ElMessageBox.prompt('请输入新的标题', '重命名', {
                    confirmButtonText: '确定',
                    cancelButtonText: '取消',
                    inputValue: data.title || ''
                });
                if (!value || value.trim() === data.title) return;
                await axios.put(`${API_BASE_URL}/chapters/${data.id}`, { title: value.trim() });
                ElMessage.success('已重命名');
                await this.loadChapters();
            } catch (e) {
                if (e === 'cancel') return;
                console.error(e);
                ElMessage.error('重命名失败');
            }
        },
        async deleteNode(data) {
            try {
                const resp = await axios.delete(`${API_BASE_URL}/chapters/${data.id}`);
                if (resp.data && resp.data.success) {
                    ElMessage.success(`已删除，包含 ${resp.data.deleted_count||1} 个节点`);
                    // 如果当前打开的章节被删，清空右侧
                    if (this.currentChapter && this.currentChapter.id === data.id) {
                        this.currentChapter = null;
                    }
                    await this.loadChapters();
                } else {
                    ElMessage.error(resp.data?.message || '删除失败');
                }
            } catch (e) {
                console.error(e);
                ElMessage.error('删除失败');
            }
        },

        // -------------- 新建 卷/章/页 --------------
        async createVolume() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }
            try {
                const { value } = await ElMessageBox.prompt('请输入卷标题', '新建卷', {
                    confirmButtonText: '创建',
                    cancelButtonText: '取消',
                    inputValue: ''
                });
                const title = (value || '').trim();
                if (!title) return;
                await axios.post(`${API_BASE_URL}/chapters`, {
                    book_id: this.currentBookId,
                    parent_id: null,
                    title,
                    level: 1
                });
                ElMessage.success('已创建卷');
                await this.loadChapters();
            } catch (e) { /* 取消不提示 */ }
        },
        getAncestorId(targetLevel) {
            // 从选中的树节点向上找指定层级
            let node = this.selectedTreeNode;
            while (node) {
                const d = node.data || {};
                if (d.level === targetLevel) return d.id;
                node = node.parent;
            }
            return null;
        },
        async createChapter() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }
            // 章必须挂到卷下
            let volumeId = null;
            if (this.selectedTreeData) {
                if (this.selectedTreeData.level === 1) volumeId = this.selectedTreeData.id;
                else volumeId = this.getAncestorId(1);
            }
            if (!volumeId) {
                ElMessage.warning('请先在目录中选择一个卷或其子节点');
                return;
            }
            try {
                const { value } = await ElMessageBox.prompt('请输入章标题', '新建章', {
                    confirmButtonText: '创建',
                    cancelButtonText: '取消',
                    inputValue: ''
                });
                const title = (value || '').trim();
                if (!title) return;
                await axios.post(`${API_BASE_URL}/chapters`, {
                    book_id: this.currentBookId,
                    parent_id: volumeId,
                    title,
                    level: 2
                });
                ElMessage.success('已创建章');
                await this.loadChapters();
            } catch (e) { /* 取消不提示 */ }
        },
        async createPage() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }
            // 页必须挂到章下
            let chapterId = null;
            if (this.selectedTreeData) {
                if (this.selectedTreeData.level === 2) chapterId = this.selectedTreeData.id;
                else chapterId = this.getAncestorId(2);
            }
            if (!chapterId) {
                ElMessage.warning('请先在目录中选择一个章或其子节点');
                return;
            }
            try {
                const { value } = await ElMessageBox.prompt('请输入页标题（可填数字文件名）', '新建页', {
                    confirmButtonText: '创建',
                    cancelButtonText: '取消',
                    inputValue: ''
                });
                const title = (value || '').trim();
                if (!title) return;
                await axios.post(`${API_BASE_URL}/chapters`, {
                    book_id: this.currentBookId,
                    parent_id: chapterId,
                    title,
                    level: 3
                });
                ElMessage.success('已创建页');
                await this.loadChapters();
            } catch (e) { /* 取消不提示 */ }
        },
        // ==================== 页列表与分页 ====================
        openPageList() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }
            this.pageScopeNodeId = null;
            this.pageDialogVisible = true;
            this.refreshPageList();
        },
        async refreshPageList() {
            try {
                this.pageListLoading = true;
                // 确保章节为最新
                await this.loadChapters();
                const flat = [];

                const walk = (nodes) => {
                    if (!nodes) return;
                    for (const n of nodes) {
                        const isLeaf = !n.children || n.children.length === 0;
                        if (isLeaf || n.level === 3) {
                            flat.push({ id: n.id, title: n.title, level: n.level, order_num: n.order_num });
                        }
                        if (n.children && n.children.length) walk(n.children);
                    }
                };

                if (this.pageScopeNodeId) {
                    // 仅收集指定卷(id=pageScopeNodeId)之下的所有页
                    const scopedWalk = (nodes, inside=false) => {
                        if (!nodes) return;
                        for (const n of nodes) {
                            const nowInside = inside || (n.id === this.pageScopeNodeId);
                            const isLeaf = !n.children || n.children.length === 0;
                            if ((isLeaf || n.level === 3) && nowInside && n.level === 3) {
                                flat.push({ id: n.id, title: n.title, level: n.level, order_num: n.order_num });
                            }
                            if (n.children && n.children.length) scopedWalk(n.children, nowInside);
                        }
                    };
                    scopedWalk(this.chapters, false);
                } else {
                    walk(this.chapters);
                }

                // 只显示末级（节）页面，按顺序
                this.pageList = flat
                    .filter(i => i.level === 3)
                    .sort((a,b)=> (a.order_num||0)-(b.order_num||0));
                this.pageCurrent = 1;
            } finally {
                this.pageListLoading = false;
            }
        },
        getChapterImage(row) {
            // 按需获取图片URL，做一个简易缓存
            this._pageDetailCache = this._pageDetailCache || {};
            const cached = this._pageDetailCache[row.id];
            if (cached) return this.apiBaseUrl.replace(/\/api\/?$/, '') + cached;
            if (row._fetching) return '';
            row._fetching = true;
            axios.get(`${API_BASE_URL}/chapters/${row.id}`).then(res=>{
                row._fetching = false;
                if (res.data && res.data.success && res.data.data.image_url) {
                    this._pageDetailCache[row.id] = res.data.data.image_url;
                    this.renderKey++;
                }
            }).catch(()=>{ row._fetching = false; });
            return '';
        },
        async gotoChapter(row) {
            try {
                const res = await axios.get(`${API_BASE_URL}/chapters/${row.id}`);
                if (res.data && res.data.success) {
                    this.currentChapter = res.data.data;
                    this.activeTab = 'text';
                    await this.loadAnnotations(row.id);
                    this.pageDialogVisible = false;
                }
            } catch (e) {
                ElMessage.error('打开章节失败');
            }
        },
        async ocrSinglePage(row) {
            try {
                this.ocrProcessingId = row.id;
                const resp = await fetch(`${API_BASE_URL}/chapters/${row.id}/process-image`, { method: 'POST' });
                const data = await resp.json();
                if (data.success) {
                    ElMessage.success('该页OCR完成');
                    // 刷新当前打开的章节
                    if (this.currentChapter && this.currentChapter.id === row.id) {
                        await this.loadChapterDetail(row.id);
                        await this.loadAnnotations(row.id);
                    }
                } else {
                    ElMessage.error(data.message || 'OCR失败');
                }
            } catch (e) {
                ElMessage.error(e.message || 'OCR失败');
            } finally {
                this.ocrProcessingId = null;
            }
        },
        // ==================== 书目管理 ====================
        async loadBooks() {
            try {
                const response = await axios.get(`${API_BASE_URL}/books`);
                if (response.data.success) {
                    let allBooks = response.data.data || [];
                    
                    // 过滤掉已隐藏的书目
                    const hiddenBooks = JSON.parse(localStorage.getItem('hidden_books') || '[]');
                    this.books = allBooks.filter(b => !hiddenBooks.includes(b.id));

                    // 若数据库暂无书目，则从样本根目录自动导入一批
                    if (this.books.length === 0 && allBooks.length === 0) {
                        try {
                            const imp = await axios.post(`${API_BASE_URL}/books/auto-import-from-fs`, {});
                            if (imp.data && imp.data.success) {
                                if (imp.data.imported > 0) {
                                    ElMessage.success(`已从样本目录导入 ${imp.data.imported} 本书`);
                                }
                                // 重新加载
                                const r2 = await axios.get(`${API_BASE_URL}/books`);
                                if (r2.data && r2.data.success) {
                                    allBooks = r2.data.data || [];
                                    this.books = allBooks.filter(b => !hiddenBooks.includes(b.id));
                                }
                            }
                        } catch (e) {
                            console.warn('自动导入样本书失败', e);
                        }
                    }
                } else {
                    const errorMsg = response.data.message || '未知错误';
                    ElMessage.error(`加载书目列表失败: ${errorMsg}`);
                    console.error('API返回错误:', response.data);
                }
            } catch (error) {
                const errorMsg = error.response?.data?.message || error.message || '网络连接失败';
                ElMessage.error(`加载书目列表失败: ${errorMsg}`);
                console.error('请求错误:', error);
                if (error.code === 'ECONNREFUSED') {
                    console.error('无法连接到后端服务，请检查后端是否运行在 http://localhost:6008');
                }
            }
        },
        
        showCreateBookDialog() {
            this.newBook = {
                title: '',
                category: '',
                author: '',
                dynasty: '',
                description: ''
            };
            this.createBookDialogVisible = true;
        },
        
        async createBook() {
            if (!this.newBook.title || !this.newBook.category || !this.newBook.author) {
                ElMessage.warning('请填写必填项：书名、分类、著者');
                return;
            }
            
            try {
                const response = await axios.post(`${API_BASE_URL}/books`, this.newBook);
                if (response.data.success) {
                    ElMessage.success('书目创建成功');
                    this.createBookDialogVisible = false;
                    await this.loadBooks();
                }
            } catch (error) {
                ElMessage.error('创建书目失败');
                console.error(error);
            }
        },
        
        async handleLeftMenuOpen(index) {
            // index format: book-<id>
            const m = String(index || '').match(/^book-(\d+)$/);
            if (!m) return;
            const bookId = parseInt(m[1]);

            // 自动切换到该书（如果尚未选中）
            if (this.currentBookId !== bookId) {
                this.handleBookSelect(bookId);
            }

            if (this.leftBookVolumesLoading[bookId]) return;

            const loadVolumes = async () => {
                const resp = await axios.get(`${API_BASE_URL}/books/${bookId}/chapters`);
                if (resp.data && resp.data.success) {
                    const vols = (resp.data.data || []).filter(n => (n.level === 1));
                    this.leftBookVolumes = { ...this.leftBookVolumes, [bookId]: vols.map(v => ({ id: v.id, title: v.title })) };
                    return vols.length;
                }
                return 0;
            };

            this.leftBookVolumesLoading = { ...this.leftBookVolumesLoading, [bookId]: true };
            try {
                // 第一次尝试：直接加载已有卷
                let count = await loadVolumes();
                if (count === 0) {
                    // 若当前书没有卷，尝试按目录结构自动导入（只针对该书）
                    try {
                        const imp = await axios.post(`${API_BASE_URL}/books/${bookId}/import-from-structure`, { create_volumes: true, auto_ocr: false });
                        if (imp.data && imp.data.success) {
                            ElMessage.success(`已从目录生成卷/页：卷 ${imp.data.volumes_created || 0}，页 ${imp.data.pages_added || 0}`);
                            count = await loadVolumes();
                        }
                    } catch (e) {
                        console.warn('自动从目录生成卷失败', e);
                    }
                }
            } catch (e) {
                console.error('加载左侧卷失败', e);
            } finally {
                this.leftBookVolumesLoading = { ...this.leftBookVolumesLoading, [bookId]: false };
            }
        },
        async handleLeftMenuSelect(index) {
            // index format: book-<bookId>-vol-<volId>
            const m = String(index || '').match(/^book-(\d+)(?:-vol-(\d+))?$/);
            if (!m) return;
            const bookId = parseInt(m[1]);
            const volId = m[2] ? parseInt(m[2]) : null;

            // 先选中该书
            if (this.currentBookId !== bookId) {
                await this.handleBookSelect(bookId);
            }

            if (volId) {
                // 选择卷：
                // 1) 右侧目录树限定到该卷
                this.rightScopeVolumeId = volId;
                // 2) 页列表仅显示该卷
                this.pageScopeNodeId = volId;
                this.pageDialogVisible = true;
                await this.refreshPageList();
            } else {
                // 只点了“打开书籍”，清空限定，右侧显示全书结构
                this.rightScopeVolumeId = null;
                this.pageScopeNodeId = null;
            }
        },
        async handleBookSelect(bookId) {
            this.currentBookId = parseInt(bookId);
            this.currentChapter = null;
            this.rightScopeVolumeId = null;  // 重置限定卷
            this.pageScopeNodeId = null;     // 重置限定页范围
            await this.loadBookDetails(bookId);
            await this.loadChapters();
            await this.loadKeywords();
        },
        
        async importBooksFromFs() {
            try {
                const res = await axios.post(`${API_BASE_URL}/books/auto-import-from-fs`, {});
                if (res.data && res.data.success) {
                    const n = res.data.imported || 0;
                    if (n > 0) {
                        ElMessage.success(`已从样本目录导入 ${n} 本书`);
                    } else {
                        ElMessage.info('样本目录中未发现新的书目');
                    }
                    await this.loadBooks();
                } else {
                    ElMessage.error(res.data?.message || '导入失败');
                }
            } catch (e) {
                ElMessage.error(e.response?.data?.message || e.message || '导入失败');
            }
        },

        // 重命名书目
        async renameBook(book) {
            try {
                const { value } = await ElMessageBox.prompt('请输入新的书名', '重命名书目', {
                    confirmButtonText: '确定',
                    cancelButtonText: '取消',
                    inputValue: book.title || ''
                });
                if (!value || value.trim() === book.title) return;
                const resp = await axios.put(`${API_BASE_URL}/books/${book.id}`, { title: value.trim() });
                if (resp.data && resp.data.success) {
                    ElMessage.success('书目重命名成功');
                    await this.loadBooks();
                    // 如果当前选中的书被重命名，更新 currentBook
                    if (this.currentBook && this.currentBook.id === book.id) {
                        this.currentBook.title = value.trim();
                    }
                } else {
                    ElMessage.error(resp.data?.message || '重命名失败');
                }
            } catch (e) {
                if (e === 'cancel') return;
                ElMessage.error(e.response?.data?.message || e.message || '重命名失败');
            }
        },

        // 隐藏书目（前端隐藏，不删除数据库）
        async deleteBook(bookId) {
            try {
                // 读取已隐藏的列表
                const hiddenBooks = JSON.parse(localStorage.getItem('hidden_books') || '[]');
                if (!hiddenBooks.includes(bookId)) {
                    hiddenBooks.push(bookId);
                    localStorage.setItem('hidden_books', JSON.stringify(hiddenBooks));
                }

                ElMessage.success('书目已从列表中移除');
                
                // 如果移除的是当前选中的书，清空右侧
                if (this.currentBookId === bookId) {
                    this.currentBookId = null;
                    this.currentBook = null;
                    this.currentChapter = null;
                    this.chapters = [];
                    this.keywords = [];
                }
                
                // 重新加载列表（会自动过滤掉隐藏的书）
                await this.loadBooks();
            } catch (e) {
                console.error(e);
                ElMessage.error('移除失败');
            }
        },

        async createVolumeForBook(bookId) {
            try {
                // 预填建议标题：下一个两位数序号
                const exist = (this.leftBookVolumes[bookId] || []).map(v=>v.title).filter(Boolean);
                const nums = exist.map(t=>{
                    const m = String(t).match(/(\d{1,3})/);
                    return m ? parseInt(m[1],10) : NaN;
                }).filter(n=>!Number.isNaN(n));
                const next = nums.length ? Math.max(...nums)+1 : 1;
                const pad = (n)=> (n<10?`0${n}`:String(n));
                const { value } = await ElMessageBox.prompt('请输入卷标题（如 01）', '新建卷', { inputValue: pad(next) });
                const title = (value||'').trim();
                if (!title) return;
                const resp = await axios.post(`${API_BASE_URL}/chapters`, { book_id: bookId, parent_id: null, title, level: 1 });
                if (resp.data && resp.data.success) {
                    ElMessage.success('已创建卷');
                    await this.loadLeftVolumes(bookId);
                    if (this.currentBookId === bookId) await this.loadChapters();
                }
            } catch (e) {
                if (e === 'cancel') return;
                ElMessage.error(e.response?.data?.message || e.message || '创建失败');
            }
        },
        async deleteVolumeUnderBook(bookId, volId) {
            try {
                await ElMessageBox.confirm('确定删除该卷及其所有下级内容吗？', '删除确认', { type: 'warning' });
                const resp = await axios.delete(`${API_BASE_URL}/chapters/${volId}`);
                if (resp.data && resp.data.success) {
                    ElMessage.success('已删除卷');
                    if (this.rightScopeVolumeId === volId) this.rightScopeVolumeId = null;
                    await this.loadLeftVolumes(bookId);
                    if (this.currentBookId === bookId) await this.loadChapters();
                } else {
                    ElMessage.error(resp.data?.message || '删除失败');
                }
            } catch (e) {
                if (e === 'cancel') return;
                ElMessage.error(e.response?.data?.message || e.message || '删除失败');
            }
        },
        async renameVolume(volId, currentTitle) {
            try {
                const { value } = await ElMessageBox.prompt('请输入新的卷标题', '重命名卷', { inputValue: currentTitle || '' });
                const title = (value||'').trim();
                if (!title) return;
                const resp = await axios.put(`${API_BASE_URL}/chapters/${volId}`, { title });
                if (resp.data && resp.data.success) {
                    ElMessage.success('已重命名');
                    // 找到该卷属于哪个书
                    let bookId = null;
                    for (const k of Object.keys(this.leftBookVolumes || {})) {
                        const arr = this.leftBookVolumes[k] || [];
                        if (arr.find(v => v.id === volId)) { bookId = parseInt(k); break; }
                    }
                    if (bookId) await this.loadLeftVolumes(bookId);
                    if (this.currentBookId === bookId) await this.loadChapters();
                } else {
                    ElMessage.error(resp.data?.message || '重命名失败');
                }
            } catch (e) {
                if (e === 'cancel') return;
                ElMessage.error(e.response?.data?.message || e.message || '重命名失败');
            }
        },
        async createChapterUnderVolume(bookId, volId) {
            try {
                const { value } = await ElMessageBox.prompt('请输入章标题', '新建章', { inputValue: '' });
                const title = (value||'').trim();
                if (!title) return;
                const resp = await axios.post(`${API_BASE_URL}/chapters`, { book_id: bookId, parent_id: volId, title, level: 2 });
                if (resp.data && resp.data.success) {
                    ElMessage.success('已创建章');
                    if (this.currentBookId === bookId) await this.loadChapters();
                }
            } catch (e) { if (e !== 'cancel') ElMessage.error(e.response?.data?.message || e.message || '创建失败'); }
        },
        async createPageUnderVolume(bookId, volId) {
            try {
                const { value } = await ElMessageBox.prompt('请输入页标题（可为文件名数字）', '新建页', { inputValue: '' });
                const title = (value||'').trim();
                if (!title) return;
                const resp = await axios.post(`${API_BASE_URL}/chapters`, { book_id: bookId, parent_id: volId, title, level: 3 });
                if (resp.data && resp.data.success) {
                    ElMessage.success('已创建页');
                    if (this.currentBookId === bookId) await this.loadChapters();
                }
            } catch (e) { if (e !== 'cancel') ElMessage.error(e.response?.data?.message || e.message || '创建失败'); }
        },
        async loadLeftVolumes(bookId) {
            try {
                this.leftBookVolumesLoading = { ...this.leftBookVolumesLoading, [bookId]: true };
                const resp = await axios.get(`${API_BASE_URL}/books/${bookId}/chapters`);
                if (resp.data && resp.data.success) {
                    const vols = (resp.data.data || []).filter(n => (n.level === 1));
                    this.leftBookVolumes = { ...this.leftBookVolumes, [bookId]: vols.map(v => ({ id: v.id, title: v.title })) };
                }
            } finally {
                this.leftBookVolumesLoading = { ...this.leftBookVolumesLoading, [bookId]: false };
            }
        },

        async loadBookDetails(bookId) {
            try {
                const response = await axios.get(`${API_BASE_URL}/books/${bookId}`);
                if (response.data.success) {
                    this.currentBook = response.data.data;
                }
            } catch (error) {
                console.error('加载书籍详情失败:', error);
                this.currentBook = null;
            }
        },
        
        // ==================== 章节管理 ====================
        async loadChapters() {
            if (!this.currentBookId) return;
            
            try {
                const response = await axios.get(`${API_BASE_URL}/books/${this.currentBookId}/chapters`);
                if (response.data.success) {
                    this.chapters = response.data.data;
                }
            } catch (error) {
                ElMessage.error('加载章节列表失败');
                console.error(error);
            }
        },
        
        showCreateChapterDialog() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }
            this.newChapter = {
                title: '',
                level: 1,
                content: ''
            };
            this.createChapterDialogVisible = true;
        },
        
        async createChapter() {
            if (!this.newChapter.title) {
                ElMessage.warning('请输入章节标题');
                return;
            }
            
            try {
                const response = await axios.post(`${API_BASE_URL}/chapters`, {
                    book_id: this.currentBookId,
                    ...this.newChapter
                });
                if (response.data.success) {
                    ElMessage.success('章节创建成功');
                    this.createChapterDialogVisible = false;
                    await this.loadChapters();
                }
            } catch (error) {
                ElMessage.error('创建章节失败');
                console.error(error);
            }
        },
        
        async handleChapterClick(data, node) {
            // 记录当前选中的树节点与数据，供“新建章/页”与拖拽使用
            this.selectedTreeNode = node;
            this.selectedTreeData = data;
            // 点击任意节点：若该节点对应有图片（标题页或普通页），则打开；否则仅展开/折叠
            try {
                const resp = await axios.get(`${API_BASE_URL}/chapters/${data.id}`);
                if (resp.data && resp.data.success && (resp.data.data.image_url || resp.data.data.image_path)) {
                    this.currentChapter = resp.data.data;
                    this.activeTab = 'text';
                    this.ocrStatus = 'idle';
                    await this.loadAnnotations(data.id);
                    this.renderKey++;
                    return;
                }
                // 无图片→作为目录节点处理
                if (node && typeof node.expand === 'function') node.expand(!node.expanded);
                ElMessage.info('该节点无对应页，请展开选择下级页');
            } catch (error) {
                // 如果请求失败，仍然进行展开/折叠，避免“无反应”的体验
                if (node && typeof node.expand === 'function') node.expand(!node.expanded);
                console.error('加载章节内容失败', error);
                ElMessage.error('加载章节内容失败');
            }
        },

        // 扫描并添加未识别的页面
        async scanUnprocessedPages() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }

            this.scanningPages = true;

            try {
                // 先扫描未处理的页面
                const scanResponse = await axios.post(
                    `${API_BASE_URL}/books/${this.currentBookId}/scan-unprocessed-pages`
                );

                if (!scanResponse.data.success) {
                    ElMessage.error(scanResponse.data.message);
                    return;
                }

                const unprocessedCount = scanResponse.data.unprocessed_images;

                if (unprocessedCount === 0) {
                    ElMessage.info('所有页面都已添加，无需处理');
                    return;
                }

                // 显示确认对话框
                await ElMessageBox.confirm(
                    `发现 ${unprocessedCount} 个未识别的页面图片，是否添加到目录？\n\n` +
                    `总图片数: ${scanResponse.data.total_images}\n` +
                    `已处理: ${scanResponse.data.processed_images}\n` +
                    `未处理: ${unprocessedCount}\n\n` +
                    `添加后可以在“批量OCR识别”或“文本标引”中继续处理。`,
                    '发现未识别页面',
                    {
                        confirmButtonText: '立即添加',
                        cancelButtonText: '取消',
                        type: 'info',
                        dangerouslyUseHTMLString: false
                    }
                );

                // 添加未处理的页面
                const addResponse = await axios.post(
                    `${API_BASE_URL}/books/${this.currentBookId}/add-unprocessed-pages`,
                    { auto_ocr: false }
                );

                if (addResponse.data.success) {
                    ElMessage.success(
                        `成功添加 ${addResponse.data.added_count} 个页面！`
                    );

                    // 刷新章节列表
                    await this.loadChapters();
                } else {
                    ElMessage.error(addResponse.data.message);
                }

            } catch (error) {
                if (error === 'cancel') return;
                if (error.response && error.response.data) {
                    ElMessage.error(error.response.data.message || '操作失败');
                } else {
                    ElMessage.error('扫描失败，请检查书籍目录是否存在');
                }
                console.error('扫描未识别页面失败:', error);
            } finally {
                this.scanningPages = false;
            }
        },

        // 从目录结构导入卷和页
        async importFromStructure() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }

            try {
                await ElMessageBox.confirm(
                    '将根据书籍目录的子目录结构自动创建卷和页。\n\n' +
                    '例如：本草分经/01/图片 → 创建卷"01"，将图片添加为页\n\n' +
                    '此操作会：\n' +
                    '1. 扫描书籍目录下的所有子目录\n' +
                    '2. 为每个子目录创建一个"卷"\n' +
                    '3. 将子目录下的所有图片作为"页"添加到对应的卷下',
                    '从目录结构导入',
                    {
                        confirmButtonText: '开始导入',
                        cancelButtonText: '取消',
                        type: 'warning'
                    }
                );
            } catch {
                return;
            }

            try {
                ElMessage.info('正在导入，请稍候...');
                
                const response = await axios.post(
                    `${API_BASE_URL}/books/${this.currentBookId}/import-from-structure`,
                    { create_volumes: true, auto_ocr: false }
                );

                if (response.data.success) {
                    const data = response.data;
                    ElMessage.success(
                        `导入成功！\n` +
                        `创建卷数：${data.volumes_created}\n` +
                        `添加页数：${data.pages_added}`
                    );
                    
                    // 刷新章节列表
                    await this.loadChapters();
                } else {
                    ElMessage.error(response.data.message || '导入失败');
                }
            } catch (error) {
                if (error.response && error.response.data) {
                    ElMessage.error(error.response.data.message || '导入失败');
                } else {
                    ElMessage.error('导入失败: ' + (error.message || '未知错误'));
                }
                console.error('导入失败:', error);
            }
        },

        // 批量OCR识别（简体+自动加标点）
        async batchOcrPunctuated() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }
            try {
                await ElMessageBox.confirm(
                    '将对当前书籍的所有页面执行批量OCR识别，并输出“带标点的简体中文”。\n\n提示：请先使用“添加未识别页面”将页面加入目录。',
                    '确认批量识别（加标点）',
                    { type: 'warning' }
                );
            } catch {
                return;
            }

            this.batchOcrLoading = true;
            try {
                const resp = await axios.post(`${API_BASE_URL}/books/${this.currentBookId}/batch-ocr-punctuated`, {});
                if (resp.data && resp.data.success) {
                    ElMessage.success(resp.data.message || '批量OCR识别（加标点）完成');
                    await this.loadChapters();
                    if (this.currentChapter && this.currentChapter.id) {
                        await this.loadChapterDetail(this.currentChapter.id);
                        await this.loadAnnotations(this.currentChapter.id);
                    }
                } else {
                    ElMessage.error(resp.data.message || '批量OCR识别（加标点）失败');
                }
            } catch (e) {
                console.error(e);
                ElMessage.error(e.response?.data?.message || e.message || '批量OCR识别（加标点）失败');
            } finally {
                this.batchOcrLoading = false;
            }
        },

        // 批量关键词提取与标注
        async batchKeywordAnnotate() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }
            try {
                await ElMessageBox.confirm(
                    '将对当前书籍的所有章节文本执行“关键词提取与标注”。\n\n提示：推荐在完成“批量OCR识别（加标点）”后执行本步骤。',
                    '确认批量关键词标注',
                    { type: 'warning' }
                );
            } catch {
                return;
            }

            this.batchAnnotateLoading = true;
            try {
                const resp = await axios.post(`${API_BASE_URL}/books/${this.currentBookId}/batch-keyword-annotate`, {});
                if (resp.data && resp.data.success) {
                    const d = resp.data.data || {};
                    ElMessage.success(resp.data.message || `完成：标注${d.annotations_created||0}，关键词${d.keywords_extracted||0}`);
                    await this.loadKeywords();
                    if (this.currentChapter) {
                        await this.loadAnnotations(this.currentChapter.id);
                    }
                } else {
                    ElMessage.error(resp.data.message || '批量关键词标注失败');
                }
            } catch (e) {
                console.error(e);
                ElMessage.error(e.response?.data?.message || e.message || '批量关键词标注失败');
            } finally {
                this.batchAnnotateLoading = false;
            }
        },

        async loadChapterDetail(chapterId) {
            try {
                const response = await axios.get(`${API_BASE_URL}/chapters/${chapterId}`);
                if (response.data.success) {
                    this.currentChapter = response.data.data;
                }
            } catch (error) {
                console.error('重新加载章节失败:', error);
            }
        },
        

        
        getLevelType(level) {
            const types = ['', 'danger', 'warning', 'info']; // 1=卷,2=章,3=页
            return types[level] || '';
        },
        
        getLevelName(level) {
            if (level === 1) return '卷';
            if (level === 2) return '章';
            if (level === 3) return '节';
            if (level >= 4) return '目';
            return '';
        },

        isPageNode(data, node) {
            // 判断是否应该显示为“页”
            // 1. 必须是末端节点（没有子节点）
            if (data.children && data.children.length > 0) return false;
            
            // 2. 如果有图片路径，肯定是页
            if (data.image_path || data.image_code) return true;
            
            // 3. 如果层级很深(>=3)且没有子节点，默认视为页
            // 但如果用户明确它是“节”（通过命名等），这里暂无法区分，
            // 只能约定：没有子节点的深层节点，暂且当作页显示
            return data.level >= 3;
        },

        // 统计某节点下的页数（递归统计末端节点）
        countPages(node) {
            if (!node) return 0;
            let cnt = 0;
            const dfs = (n) => {
                if (!n) return;
                // 如果是末端节点且层级>=3，视为页
                if ((!n.children || n.children.length === 0) && n.level >= 3) {
                    cnt += 1;
                }
                if (n.children && n.children.length) {
                    n.children.forEach(dfs);
                }
            };
            dfs(node);
            return cnt;
        },
        
        // ==================== 关键词管理 ====================
        async loadKeywords() {
            if (!this.currentBookId) return;
            
            try {
                const response = await axios.get(`${API_BASE_URL}/books/${this.currentBookId}/keywords`);
                if (response.data.success) {
                    this.keywords = response.data.data;
                }
            } catch (error) {
                ElMessage.error('加载关键词失败');
                console.error(error);
            }
        },
        
        async addKeyword() {
            if (!this.newKeyword.keyword) {
                ElMessage.warning('请输入关键词');
                return;
            }
            
            try {
                const response = await axios.post(`${API_BASE_URL}/keywords`, {
                    book_id: this.currentBookId,
                    keyword: this.newKeyword.keyword,
                    keyword_type: this.newKeyword.type
                });
                if (response.data.success) {
                    ElMessage.success('关键词添加成功');
                    this.newKeyword.keyword = '';
                    await this.loadKeywords();
                }
            } catch (error) {
                ElMessage.error('添加关键词失败');
                console.error(error);
            }
        },
        
        filterKeywords(type) {
            return this.keywords.filter(kw => kw.type === type);
        },

        filterAnnotations(type) {
            if (!this.annotations) return [];
            return this.annotations.filter(ann => ann.type === type);
        },
        
        getKeywordTagType(type) {
            const types = {
                '病症': 'danger',
                '方剂': 'primary',
                '药材': 'success',
                '术语': 'warning'
            };
            return types[type] || '';
        },
        
        async deleteKeyword(id) {
            try {
                await ElMessageBox.confirm('确定要删除这个关键词吗？', '提示', {
                    type: 'warning'
                });
                
                // 调用删除API
                const response = await axios.delete(`${API_BASE_URL}/keywords/${id}`);
                
                if (response.data.success) {
                    ElMessage.success('删除成功');
                    await this.loadKeywords();
                } else {
                    ElMessage.error('删除失败: ' + response.data.message);
                }
            } catch (error) {
                if (error.response) {
                    ElMessage.error('删除失败');
                    console.error(error);
                }
                // 如果是取消操作，不显示错误
            }
        },

        async editKeyword(kw) {
            try {
                const { value } = await ElMessageBox.prompt('修改关键词', '编辑', {
                    confirmButtonText: '保存',
                    cancelButtonText: '取消',
                    inputValue: kw.keyword,
                    inputPlaceholder: '输入新的关键词名称'
                });
                if (value && value.trim() && value.trim() !== kw.keyword) {
                    const response = await axios.put(`${API_BASE_URL}/keywords/${kw.id}`, {
                        keyword: value.trim()
                    });
                    if (response.data.success) {
                        ElMessage.success('修改成功');
                        await this.loadKeywords();
                    } else {
                        ElMessage.error('修改失败: ' + response.data.message);
                    }
                }
            } catch (error) {
                if (error !== 'cancel' && error.response) {
                    ElMessage.error('修改失败');
                    console.error(error);
                }
            }
        },

        async changeKeywordType(kw) {
            try {
                const types = ['病证', '方剂', '药材', '术语', '页关键词'];
                const { value } = await ElMessageBox.prompt(
                    `当前类型: ${kw.type || kw.keyword_type}\n请输入新类型（病证/方剂/药材/术语/页关键词）`,
                    '修改类型',
                    {
                        confirmButtonText: '保存',
                        cancelButtonText: '取消',
                        inputValue: kw.type || kw.keyword_type || '',
                        inputPlaceholder: '输入类型'
                    }
                );
                if (value && value.trim()) {
                    const response = await axios.put(`${API_BASE_URL}/keywords/${kw.id}`, {
                        keyword_type: value.trim()
                    });
                    if (response.data.success) {
                        ElMessage.success('类型修改成功');
                        await this.loadKeywords();
                    } else {
                        ElMessage.error('修改失败: ' + response.data.message);
                    }
                }
            } catch (error) {
                if (error !== 'cancel' && error.response) {
                    ElMessage.error('修改失败');
                    console.error(error);
                }
            }
        },

        // ==================== 页级注释增删改 ====================
        async addPageAnnotation() {
            if (!this.currentChapter) {
                ElMessage.warning('请先选择一个页面');
                return;
            }
            try {
                const { value } = await ElMessageBox.prompt('输入关键词', '添加本页关键词', {
                    confirmButtonText: '添加',
                    cancelButtonText: '取消',
                    inputPlaceholder: '输入关键词'
                });
                if (value && value.trim()) {
                    const response = await axios.post(
                        `${API_BASE_URL}/chapters/${this.currentChapter.id}/annotations`,
                        { text: value.trim(), type: '页关键词' }
                    );
                    if (response.data.success) {
                        ElMessage.success('添加成功');
                        await this.loadAnnotations(this.currentChapter.id);
                    } else {
                        ElMessage.error('添加失败: ' + response.data.message);
                    }
                }
            } catch (error) {
                if (error !== 'cancel' && error.response) {
                    ElMessage.error('添加失败');
                    console.error(error);
                }
            }
        },

        async editAnnotation(ann) {
            try {
                const { value } = await ElMessageBox.prompt('修改关键词', '编辑', {
                    confirmButtonText: '保存',
                    cancelButtonText: '取消',
                    inputValue: ann.text,
                    inputPlaceholder: '输入新的关键词'
                });
                if (value && value.trim() && value.trim() !== ann.text) {
                    const response = await axios.put(`${API_BASE_URL}/annotations/${ann.id}`, {
                        text: value.trim()
                    });
                    if (response.data.success) {
                        ElMessage.success('修改成功');
                        await this.loadAnnotations(this.currentChapter.id);
                    } else {
                        ElMessage.error('修改失败: ' + response.data.message);
                    }
                }
            } catch (error) {
                if (error !== 'cancel' && error.response) {
                    ElMessage.error('修改失败');
                    console.error(error);
                }
            }
        },

        async deleteAnnotation(annId) {
            try {
                await ElMessageBox.confirm('确定要删除这个关键词吗？', '提示', {
                    type: 'warning'
                });
                const response = await axios.delete(`${API_BASE_URL}/annotations/${annId}`);
                if (response.data.success) {
                    ElMessage.success('删除成功');
                    await this.loadAnnotations(this.currentChapter.id);
                } else {
                    ElMessage.error('删除失败: ' + response.data.message);
                }
            } catch (error) {
                if (error !== 'cancel' && error.response) {
                    ElMessage.error('删除失败');
                    console.error(error);
                }
            }
        },

        // ==================== 通用方法 ====================
        getImageUrl(imagePath) {
            if (!imagePath) return '';
            // 如果是绝对路径，使用 /api/chapters/<id>/image
            if (this.currentChapter && this.currentChapter.id) {
                return `${this.apiBaseUrl.replace(/\/api\/?$/, '')}/api/chapters/${this.currentChapter.id}/image`;
            }
            // 否则使用 uploads 路径
            const base = this.apiBaseUrl.replace(/\/api\/?$/, '');
            return `${base}/api/uploads/${imagePath}`;
        },

        // ==================== 单页处理 - 保存文本 ====================
        async savePageContent() {
            if (!this.currentChapter) {
                ElMessage.warning('请先选择一个页面');
                return;
            }
            try {
                const response = await axios.put(`${API_BASE_URL}/chapters/${this.currentChapter.id}`, {
                    simplified_content: this.currentChapter.simplified_content,
                    content: this.currentChapter.simplified_content
                });
                if (response.data.success) {
                    ElMessage.success('文本保存成功');
                } else {
                    ElMessage.error('保存失败: ' + response.data.message);
                }
            } catch (error) {
                ElMessage.error('保存失败');
                console.error(error);
            }
        },
        
        // ==================== 文本标注 ====================
        handleTextSelection() {
            const selection = window.getSelection();
            this.selectedText = selection.toString().trim();
        },
        
        async pageTop3Keywords() {
            if (!this.currentChapter) {
                ElMessage.warning('请先选择一个章节');
                return;
            }
            try {
                ElMessage.info('正在为当前页提取Top3关键词...');
                const resp = await axios.post(`${API_BASE_URL}/chapters/${this.currentChapter.id}/top3-keywords`);
                if (resp.data && resp.data.success) {
                    ElMessage.success('提取完成');
                    await this.loadAnnotations(this.currentChapter.id);
                    await this.loadKeywords();
                } else {
                    ElMessage.error(resp.data?.message || '提取失败');
                }
            } catch (e) {
                console.error(e);
                ElMessage.error('提取失败');
            }
        },

        async autoAnnotateText() {
            if (!this.currentChapter || !this.currentChapter.content) {
                ElMessage.warning('请先输入或选择章节内容');
                return;
            }

            // 确认是否重新标注
            if (this.annotations && this.annotations.length > 0) {
                try {
                    await ElMessageBox.confirm(
                        '当前章节已有标注，重新标注将清除现有标注。是否继续？',
                        '确认重新标注',
                        {
                            confirmButtonText: '继续',
                            cancelButtonText: '取消',
                            type: 'warning'
                        }
                    );
                } catch {
                    // 用户取消
                    return;
                }
            }

            try {
                ElMessage.info('正在智能标注...');

                // 优先使用简体内容进行标注
                const textToAnnotate = this.currentChapter.simplified_content || this.currentChapter.content;

                const response = await axios.post(`${API_BASE_URL}/annotate/auto`, {
                    text: textToAnnotate
                });

                if (response.data.success) {
                    const annotations = response.data.data.annotations;
                    const count = response.data.data.count;

                    ElMessage.success(`智能标注完成！识别到 ${count} 个实体`);

                    // 先清除该章节的所有旧标注
                    try {
                        await axios.delete(`${API_BASE_URL}/chapters/${this.currentChapter.id}/annotations`);
                    } catch (error) {
                        console.warn('清除旧标注失败（可能没有旧标注）:', error);
                    }

                    // 保存所有新标注
                    for (const ann of annotations) {
                        // 保存到数据库
                        await axios.post(`${API_BASE_URL}/annotations`, {
                            chapter_id: this.currentChapter.id,
                            text: ann.entity,
                            annotation_type: ann.label,
                            position: {
                                start: ann.start_offset,
                                end: ann.end_offset
                            }
                        });

                        // 添加到关键词（后端会自动处理重复）
                        await axios.post(`${API_BASE_URL}/keywords`, {
                            book_id: this.currentBookId,
                            keyword: ann.entity,
                            keyword_type: ann.label
                        });
                    }

                    await this.loadKeywords();
                    await this.loadAnnotations(this.currentChapter.id);
                }
            } catch (error) {
                ElMessage.error('智能标注失败');
                console.error(error);
            }
        },
        
        async showAnnotations() {
            if (!this.currentChapter) {
                ElMessage.warning('请先选择一个章节');
                return;
            }
            
            const anns = this.annotations;
            if (!anns || anns.length === 0) {
                ElMessage.info('当前章节暂无标注');
                return;
            }
            
            let html = '<div style="text-align: left;">';
            html += '<h3>当前章节标注列表</h3>';
            html += '<table border="1" style="width: 100%; border-collapse: collapse;">';
            html += '<tr><th>实体</th><th>类型</th><th>位置</th></tr>';
            
            for (const ann of anns) {
                const pos = ann.position ? `${ann.position.start}-${ann.position.end}` : '-';
                html += `<tr><td>${ann.text}</td><td>${ann.type}</td><td>${pos}</td></tr>`;
            }
            
            html += '</table></div>';
            
            ElMessageBox.alert(html, '标注列表', {
                dangerouslyUseHTMLString: true,
                confirmButtonText: '关闭'
            });
        },
        
        async annotateText(type) {
            if (!this.selectedText) {
                ElMessage.warning('请先选择要标注的文本');
                return;
            }
            
            if (!this.currentChapter) {
                ElMessage.warning('请先选择一个章节');
                return;
            }
            
            try {
                const response = await axios.post(`${API_BASE_URL}/annotations`, {
                    chapter_id: this.currentChapter.id,
                    text: this.selectedText,
                    annotation_type: type
                });
                
                if (response.data.success) {
                    ElMessage.success(`已标注为：${type}`);
                    // 同时添加到关键词
                    await axios.post(`${API_BASE_URL}/keywords`, {
                        book_id: this.currentBookId,
                        keyword: this.selectedText,
                        keyword_type: type
                    });
                    await this.loadKeywords();
                    // 刷新标注列表以在右侧显示
                    await this.loadAnnotations(this.currentChapter.id);
                    this.selectedText = '';
                }
            } catch (error) {
                ElMessage.error('标注失败');
                console.error(error);
            }
        },
        
        async loadAnnotations(chapterId) {
            try {
                const response = await axios.get(`${API_BASE_URL}/chapters/${chapterId}/annotations`);
                if (response.data.success) {
                    this.annotations = response.data.data;
                }
            } catch (error) {
                console.error('加载标注失败', error);
            }
        },
        
        // ==================== OCR识别 ====================
        beforeUpload(file) {
            const isLt100M = file.size / 1024 / 1024 < 100;
            if (!isLt100M) {
                ElMessage.error('上传文件大小不能超过 100MB!');
            }
            return isLt100M;
        },
        
        async handleUploadSuccess(response, file) {
            if (response.success) {
                ElMessage.success('文件上传成功，开始识别...');
                const taskId = response.data.task_id;
                
                // 开始OCR处理
                try {
                    await axios.post(`${API_BASE_URL}/ocr/process/${taskId}`);
                    
                    // 轮询任务状态
                    this.checkOCRStatus(taskId);
                } catch (error) {
                    ElMessage.error('OCR识别启动失败');
                }
            } else {
                ElMessage.error('文件上传失败');
            }
        },
        
        async handleBatchUploadSuccess(response, file) {
            if (response.success) {
                ElMessage.success(`批量处理已开始！共 ${response.count || 0} 个文件`);
                
                this.batchProgress.show = true;
                this.batchProgress.percent = 100;
                this.batchProgress.status = 'success';
                this.batchProgress.message = '批量处理完成，正在刷新数据...';
                
                // 刷新数据
                setTimeout(async () => {
                    await this.loadChapters();
                    await this.loadKeywords();
                    this.batchProgress.show = false;
                    
                    ElMessageBox.alert(
                        '批量OCR识别和智能标注已完成！请在"目录标引"和"关键词标引"中查看结果。',
                        '处理完成',
                        { type: 'success' }
                    );
                }, 3000);
            } else {
                ElMessage.error('批量上传失败');
            }
        },

        async handleChapterOcrSuccess(response, file) {
            if (response.success) {
                ElMessage.success('OCR识别、分句和标注完成！');

                // 刷新当前章节数据
                await this.loadChapterDetail(this.currentChapter.id);
                await this.loadAnnotations(this.currentChapter.id);
                await this.loadKeywords();

                ElNotification({
                    title: '处理完成',
                    message: `识别到 ${response.data.sentences?.length || 0} 个句子，${response.data.annotations_count || 0} 个标注`,
                    type: 'success',
                    duration: 5000
                });
            } else {
                ElMessage.error(response.message || 'OCR处理失败');
            }
        },

        async processCurrentImage() {
            console.log('processCurrentImage 被调用');
            console.log('currentChapter:', this.currentChapter);

            // 检查是否有图片（image_url 或 image_path）
            if (!this.currentChapter || (!this.currentChapter.image_url && !this.currentChapter.image_path)) {
                ElMessage.error('当前章节没有图片');
                console.log('没有图片，退出');
                return;
            }

            console.log('开始OCR处理...');
            this.ocrProcessing = true;
            this.ocrStatus = 'processing';

            // 清空当前展示文本，避免视觉上“叠加/重复”误判
            if (this.currentChapter) {
                this.currentChapter.simplified_content = '';
                this.currentChapter.content = '';
            }

            try {
                const response = await fetch(`${API_BASE_URL}/chapters/${this.currentChapter.id}/process-image`, {
                    method: 'POST',
                    headers: {
                        'Content-Type': 'application/json'
                    }
                });

                const result = await response.json();

                if (result.success) {
                    this.ocrStatus = 'success';
                    ElMessage.success('OCR识别、分句和标注完成！');

                    // 刷新当前章节数据
                    await this.loadChapterDetail(this.currentChapter.id);
                    await this.loadAnnotations(this.currentChapter.id);
                    await this.loadKeywords();

                    // 计算标点覆盖率（基于已刷新章节的 simplified_content）
                    const textNow = this.currentChapter?.simplified_content || this.currentChapter?.content || '';
                    const puncts = '，。！？；：、“”‘’（）《》…—·';
                    const punctCount = (textNow || '').split('').filter(ch => puncts.includes(ch)).length;
                    const cov = textNow && textNow.length ? (punctCount / textNow.length * 100).toFixed(2) : '0.00';

                    ElNotification({
                        title: '处理完成',
                        message: `已更新带标点文本（覆盖率约 ${cov}%）`,
                        type: 'success',
                        duration: 5000
                    });
                } else {
                    this.ocrStatus = 'failed';
                    ElMessage.error(result.message || 'OCR处理失败');
                    // 失败时恢复上次内容，避免面板空白
                    await this.loadChapterDetail(this.currentChapter.id);
                }
            } catch (error) {
                this.ocrStatus = 'failed';
                console.error('OCR处理错误:', error);
                ElMessage.error('OCR处理失败: ' + error.message);
                // 失败时恢复上次内容，避免面板空白
                await this.loadChapterDetail(this.currentChapter.id);
            } finally {
                this.ocrProcessing = false;
            }
        },

        async checkOCRStatus(taskId) {
            const maxAttempts = 60; // 最多等待5分钟
            let attempts = 0;
            
            const timer = setInterval(async () => {
                attempts++;
                
                try {
                    const response = await axios.get(`${API_BASE_URL}/ocr/tasks/${taskId}`);
                    const status = response.data.data.status;
                    
                    if (status === 'completed') {
                        clearInterval(timer);
                        ElMessage.success('OCR识别完成！');
                        const result = response.data.data.result.ocr_results[0];
                        this.ocrResult = result;
                    } else if (status === 'failed') {
                        clearInterval(timer);
                        ElMessage.error('OCR识别失败：' + response.data.data.error_message);
                    } else if (attempts >= maxAttempts) {
                        clearInterval(timer);
                        ElMessage.warning('OCR识别超时，请稍后查看结果');
                    }
                } catch (error) {
                    clearInterval(timer);
                    ElMessage.error('获取OCR状态失败');
                }
            }, 5000); // 每5秒检查一次
        },
        
        // ==================== 三步自动化处理管线 ====================
        
        /**
         * 第一步：批量OCR识别 → 纯简体中文
         * 遍历书籍的所有页面，调用火山方舟 Ark API，获取纯简体中文文本（无标点）
         */
        async step1BatchOcrRecognition() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }

            // 确认开始处理
            try {
                await ElMessageBox.confirm(
                    '第1步：OCR\n\n' +
                    '将为本书所有页面执行OCR（带标点的简体中文）。\n' +
                    '若检测到未加入的图片，会先自动添加为页。',
                    '确认开始',
                    {
                        confirmButtonText: '开始处理',
                        cancelButtonText: '取消',
                        type: 'info'
                    }
                );
            } catch {
                return;
            }

            this.pipelineRunning = true;
            this.pipelineProgress.show = true;
            this.pipelineProgress.currentStep = 1;
            this.pipelineProgress.totalSteps = 3;
            this.pipelineProgress.percent = 0;
            this.pipelineProgress.status = 'processing';
            this.pipelineProgress.message = '正在执行第1步：OCR...';
            this.pipelineProgress.details = [];

            try {
                // 先扫描未加入的图片并自动添加
                try {
                    const scan = await axios.post(`${API_BASE_URL}/books/${this.currentBookId}/scan-unprocessed-pages`);
                    if (scan.data && scan.data.success) {
                        const unp = scan.data.unprocessed_images || 0;
                        const total = scan.data.total_images || 0;
                        if (total === 0) {
                            throw new Error('未在书籍目录中发现图片，请检查书籍路径或在简介中写入绝对路径');
                        }
                        if (unp > 0) {
                            this.pipelineProgress.details.push(`发现未加入的图片 ${unp} 张，正在添加为页...`);
                            const add = await axios.post(`${API_BASE_URL}/books/${this.currentBookId}/add-unprocessed-pages`, { auto_ocr: false });
                            if (!(add.data && add.data.success)) {
                                throw new Error(add.data?.message || '添加未识别页面失败');
                            }
                            this.pipelineProgress.details.push(`已添加 ${add.data.added_count || 0} 页`);
                        }
                    }
                } catch (e) {
                    // 扫描失败也不阻塞，继续尝试OCR
                    console.warn('扫描/添加未识别页面提示:', e?.message || e);
                }

                const response = await axios.post(
                    `${API_BASE_URL}/books/${this.currentBookId}/pipeline/step1-ocr`,
                    { scope_volume_id: this.rightScopeVolumeId, only_empty: this.ocrOnlyEmpty }
                );

                if (response.data.success) {
                    this.pipelineProgress.percent = 100;
                    this.pipelineProgress.message = `第1步完成！已识别 ${response.data.data.processed_count} 页`;
                    this.pipelineProgress.details.push(
                        `✓ 成功处理 ${response.data.data.processed_count} 页`,
                        `✓ 获得纯简体中文文本`,
                        `✓ 已存入数据库`
                    );

                    // 步骤1完成，等待用户操作
                } else {
                    throw new Error(response.data.message || '第1步处理失败');
                }
            } catch (error) {
                this.pipelineProgress.status = 'failed';
                this.pipelineProgress.message = `第1步失败: ${error.message || error}`;
                ElMessage.error(`第1步失败: ${error.message || error}`);
                console.error('第1步错误:', error);
            } finally {
                this.pipelineRunning = false;
            }
        },

        /**
         * 第二步：智能分级构建层级
         * 拼接全书纯文本，调用Ark API提取章节目录结构（卷、篇、章、节），重建数据库中的层级
         */
        async step2BuildHierarchy() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }

            // 如果不是从第一步自动调用，需要确认
            if (!this.pipelineRunning) {
                try {
                    await ElMessageBox.confirm(
                        '第2步：构建层级结构\n\n' +
                        '将拼接全书纯文本，调用火山方舟API提取完整的章节目录结构（卷、篇、章、节），\n' +
                        '然后重建数据库中的章节层级。\n\n' +
                        '请确保第1步已完成。',
                        '确认开始',
                        {
                            confirmButtonText: '开始处理',
                            cancelButtonText: '取消',
                            type: 'info'
                        }
                    );
                } catch {
                    return;
                }

                this.pipelineRunning = true;
                this.pipelineProgress.show = true;
            }

            this.pipelineProgress.currentStep = 2;
            this.pipelineProgress.percent = 0;
            this.pipelineProgress.status = 'processing';
            this.pipelineProgress.message = '正在执行第2步：构建层级结构...';
            this.pipelineProgress.details = [];

            try {
                const response = await axios.post(
                    `${API_BASE_URL}/books/${this.currentBookId}/pipeline/step2-build-hierarchy-only`,
                    { scope_volume_id: this.rightScopeVolumeId },
                    {
                        onDownloadProgress: (progressEvent) => {
                            if (progressEvent.lengthComputable) {
                                const percent = Math.round((progressEvent.loaded / progressEvent.total) * 100);
                                this.pipelineProgress.percent = percent;
                            }
                        }
                    }
                );

                if (response.data.success) {
                    this.pipelineProgress.percent = 100;
                    const hierarchyData = response.data.data;
                    this.pipelineProgress.message = `第2步完成！已构建层级结构`;
                    this.pipelineProgress.details = [
                        `✓ 识别出 ${hierarchyData?.titles ?? 0} 个标题（卷/章/节）`,
                        `✓ 所有页面已挂载到最近的上级标题之下`,
                        `✓ 保留每一页与图片的一一对应`
                    ];

                    // 刷新章节列表
                    await this.loadChapters();

                    // 步骤2完成，等待用户操作
                } else {
                    throw new Error(response.data.message || '第2步处理失败');
                }
            } catch (error) {
                this.pipelineProgress.status = 'failed';
                this.pipelineProgress.message = `第2步失败: ${error.message || error}`;
                ElMessage.error(`第2步失败: ${error.message || error}`);
                console.error('第2步错误:', error);
            } finally {
                this.pipelineRunning = false;
            }
        },

        /**
         * 第三步：加标点与关键词标注
         * 遍历所有新章节，对每个章节的文本进行加标点和关键词提取
         */
        async step3PunctuationAndKeywords() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }

            // 如果不是从第二步自动调用，需要确认
            if (!this.pipelineRunning) {
                try {
                    await ElMessageBox.confirm(
                        '第3步：加标点与关键词标注\n\n' +
                        '将遍历所有章节，对每个章节的文本进行：\n' +
                        '1. 加标点处理\n' +
                        '2. 关键词提取和标注\n\n' +
                        '请确保第2步已完成。',
                        '确认开始',
                        {
                            confirmButtonText: '开始处理',
                            cancelButtonText: '取消',
                            type: 'info'
                        }
                    );
                } catch {
                    return;
                }

                this.pipelineRunning = true;
                this.pipelineProgress.show = true;
            }

            this.pipelineProgress.currentStep = 3;
            this.pipelineProgress.percent = 0;
            this.pipelineProgress.status = 'processing';
            this.pipelineProgress.message = '正在执行第3步：逐页关键词批量标注...';
            this.pipelineProgress.details = [];

            // 开始轮询当前页注释，实现"边处理边显示"（5秒间隔，减少日志）
            try { if (this.annotationPollTimer) { clearInterval(this.annotationPollTimer); this.annotationPollTimer = null; } } catch(e) {}
            this.annotationPollTimer = setInterval(async () => {
                try {
                    if (this.currentChapter && this.currentChapter.id) {
                        await this.loadAnnotations(this.currentChapter.id);
                    }
                } catch (e) {}
            }, 5000);

            try {
                const response = await axios.post(
                    `${API_BASE_URL}/books/${this.currentBookId}/pipeline/step3-top3-page-keywords`,
                    { scope_volume_id: this.rightScopeVolumeId, only_empty: this.kwOnlyEmpty },
                    {
                        onUploadProgress: (progressEvent) => {
                            const percent = Math.round((progressEvent.loaded / progressEvent.total) * 100);
                            this.pipelineProgress.percent = percent;
                        }
                    }
                );

                if (response.data.success) {
                    this.pipelineProgress.percent = 100;
                    const resultData = response.data.data || {};
                    this.pipelineProgress.status = 'success';
                    this.pipelineProgress.message = '✓ 页级Top3关键词完成';
                    this.pipelineProgress.details = [
                        `✓ 处理页数：${resultData.processed_pages || 0} / ${resultData.total_pages || 0}`,
                        `✓ 创建页关键词标注：${resultData.annotations_created || 0}`,
                        `✓ 新增关键词：${resultData.keywords_created || 0}`
                    ];

                    // 刷新数据
                    await this.loadChapters();
                    await this.loadKeywords();

                    // 结束轮询
                    try { if (this.annotationPollTimer) { clearInterval(this.annotationPollTimer); this.annotationPollTimer = null; } } catch(e) {}
                    // 显示完成提示
                    setTimeout(() => {
                        ElMessageBox.alert(
                            `<div style="text-align: left;">
                                <h3>✓ 三步处理管线完成！</h3>
                                <p><strong>第1步：</strong>已完成批量OCR识别，获得纯简体中文文本</p>
                                <p><strong>第2步：</strong>已完成层级结构构建</p>
                                <p><strong>第3步：</strong>页级Top3关键词已提取</p>
                            </div>`,
                            '处理完成',
                            {
                                dangerouslyUseHTMLString: true,
                                type: 'success',
                                confirmButtonText: '查看结果'
                            }
                        );
                        this.pipelineProgress.show = false;
                    }, 1000);
                } else {
                    throw new Error(response.data.message || '第3步处理失败');
                }
            } catch (error) {
                this.pipelineProgress.status = 'failed';
                this.pipelineProgress.message = `第3步失败: ${error.message || error}`;
                ElMessage.error(`第3步失败: ${error.message || error}`);
                console.error('第3步错误:', error);
            } finally {
                this.pipelineRunning = false;
            }
        },

        /**
         * 启动完整的三步处理管线
         */
        async startFullPipeline() {
            if (!this.currentBookId) {
                ElMessage.warning('请先选择一本书');
                return;
            }

            try {
                await ElMessageBox.confirm(
                    '启动完整处理管线\n\n' +
                    '将按顺序执行三个步骤：\n' +
                    '1️⃣ 批量OCR识别 → 纯简体中文\n' +
                    '2️⃣ 智能分级 → 构建层级结构\n' +
                    '3️⃣ 加标点与关键词标注\n\n' +
                    '整个过程可能需要较长时间，请勿关闭窗口。',
                    '确认启动',
                    {
                        confirmButtonText: '启动处理',
                        cancelButtonText: '取消',
                        type: 'warning'
                    }
                );
            } catch {
                return;
            }

            // 开始第一步
            this.step1BatchOcrRecognition();
        },

        // ==================== 其他 ====================
        async showStatistics() {
            try {
                const response = await axios.get(`${API_BASE_URL}/statistics`);
                if (response.data.success) {
                    const stats = response.data.data;
                    ElMessageBox.alert(
                        `<div>
                            <p>书目总数：${stats.total_books}</p>
                            <p>章节总数：${stats.total_chapters}</p>
                            <p>关键词总数：${stats.total_keywords}</p>
                            <p>标注总数：${stats.total_annotations}</p>
                        </div>`,
                        '系统统计',
                        {
                            dangerouslyUseHTMLString: true
                        }
                    );
                }
            } catch (error) {
                ElMessage.error('获取统计信息失败');
            }
        },
        
        showHelp() {
            ElMessageBox.alert(
                `<div style="text-align: left;">
                    <h3>使用说明</h3>
                    <h4>1. 书目管理</h4>
                    <p>• 点击"新建"按钮创建书目（必填：书名、分类、著者）</p>
                    <p>• 在左侧列表中选择书目进行编辑</p>
                    
                    <h4>2. 目录标引</h4>
                    <p>• 创建多级章节目录结构</p>
                    <p>• 支持三个层级：卷、章、节</p>
                    
                    <h4>3. 文本标引</h4>
                    <p>• 选中文本后点击相应按钮进行标注</p>
                    <p>• 支持标注：病证、方剂、药材、术语</p>
                    
                    <h4>4. 关键词标引</h4>
                    <p>• 手动添加或从标注中自动提取关键词</p>
                    <p>• 按类型分类展示</p>
                    
                    <h4>5. OCR识别</h4>
                    <p>• 上传古籍图片进行自动识别</p>
                    <p>• 支持竖排文字（从右往左）</p>
                </div>`,
                '帮助文档',
                {
                    dangerouslyUseHTMLString: true,
                    confirmButtonText: '知道了'
                }
            );
        },
        
        // ==================== 配置状态检测 ====================
        async loadConfigStatus() {
            try {
                const response = await axios.get(`${API_BASE_URL}/config/status`);
                if (response.data.success) {
                    const data = response.data.data;
                    this.configStatus = {
                        loaded: true,
                        arkApiKeySet: data.ark_api_key_set,
                        arkModel: data.ark_model,
                        ocrProvider: data.ocr_provider,
                        punctuatorEnabled: data.punctuator_enabled
                    };
                }
            } catch (error) {
                console.error('加载配置状态失败:', error);
                this.configStatus.loaded = true;
                this.configStatus.arkApiKeySet = false;
            }
        },
        
        showConfigDialog() {
            const status = this.configStatus;
            let html = `<div style="text-align: left;">
                <h4>系统配置状态</h4>
                <table style="width: 100%; border-collapse: collapse; margin-top: 10px;">
                    <tr style="border-bottom: 1px solid #ebeef5;">
                        <td style="padding: 8px; color: #909399;">ARK_API_KEY</td>
                        <td style="padding: 8px;">
                            <span style="color: ${status.arkApiKeySet ? '#67c23a' : '#f56c6c'};">
                                ${status.arkApiKeySet ? '✓ 已配置' : '✗ 未配置'}
                            </span>
                        </td>
                    </tr>
                    <tr style="border-bottom: 1px solid #ebeef5;">
                        <td style="padding: 8px; color: #909399;">OCR模型</td>
                        <td style="padding: 8px;">${status.arkModel || '-'}</td>
                    </tr>
                    <tr style="border-bottom: 1px solid #ebeef5;">
                        <td style="padding: 8px; color: #909399;">OCR提供者</td>
                        <td style="padding: 8px;">${status.ocrProvider || '-'}</td>
                    </tr>
                    <tr>
                        <td style="padding: 8px; color: #909399;">标点器</td>
                        <td style="padding: 8px;">
                            <span style="color: ${status.punctuatorEnabled ? '#67c23a' : '#909399'};">
                                ${status.punctuatorEnabled ? '✓ 已启用' : '已禁用'}
                            </span>
                        </td>
                    </tr>
                </table>`;
            
            if (!status.arkApiKeySet) {
                html += `
                <div style="margin-top: 15px; padding: 10px; background: #fef0f0; border-radius: 4px; color: #f56c6c;">
                    <strong>⚠️ 未配置 ARK_API_KEY</strong>
                    <p style="margin: 5px 0 0 0; font-size: 12px;">
                        请在启动脚本 <code>start_doubao_only.sh</code> 中设置：<br>
                        <code>export ARK_API_KEY="your_api_key"</code>
                    </p>
                </div>`;
            }
            
            html += '</div>';
            
            ElMessageBox.alert(html, '配置信息', {
                dangerouslyUseHTMLString: true,
                confirmButtonText: '知道了'
            });
        }
    },
    
    mounted() {
        // 初始加载配置状态
        this.loadConfigStatus();
        // 初始加载书目列表
        this.loadBooks();
    }
});

// 使用Element Plus
app.use(ElementPlus);

// 挂载应用
app.mount('#app');
