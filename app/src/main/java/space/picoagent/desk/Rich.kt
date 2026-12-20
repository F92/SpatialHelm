package space.picoagent.desk

import androidx.compose.runtime.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.platform.LocalDensity
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.layout.offset as depth
import com.pico.spatial.ui.design.TextArea
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import org.json.JSONObject
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign

@Composable fun Code(text:String){
    val formatted=remember(text){buildAnnotatedString{
        text.trimEnd().lines().forEachIndexed{row,line->
            if(row>0)append("\n")
            val color=when{line.startsWith("+")->Mint;line.startsWith("-")->Color(0xff9c4a27);line.startsWith("@@")->Blue;else->Ink}
            withStyle(SpanStyle(color=color)){
                var start=0
                for(m in Regex("""\b(fun|class|let|var|const|def|function|import|return|if|else|val|true|false)\b|"[^"]*"|//.*""").findAll(line)){
                    append(line.substring(start,m.range.first))
                    withStyle(SpanStyle(color=if(m.value.startsWith('"'))skin.tones[1].ink else skin.tones[2].ink)){append(m.value)}
                    start=m.range.last+1
                }
                append(line.substring(start))
            }
        }
    }}
    Box(Modifier.fillMaxWidth().background(Wash,RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp)).horizontalScroll(rememberScrollState()).padding(16.dp,13.dp)){
        BasicText(formatted,style=TextStyle(fontSize=15.sp,lineHeight=21.sp,fontFamily=FontFamily.Monospace))
    }
}
@Composable fun DiffFile(f:JSONObject,first:Boolean){
    var open by remember(f.text("name")){mutableStateOf(first)}
    FocusBox(RoundedCornerShape(16.dp),Modifier.fillMaxWidth().height(52.dp),onClick={open=!open},contentAlignment=Alignment.CenterStart){
        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Glyph(Icon.right,18,Muted,mod=Modifier.rotate(if(open)90f else 0f))
            Label(f.text("name"),16,Ink,true,Modifier.weight(1f))
            Label("+"+f.optInt("added")+" −"+f.optInt("removed"),15,Muted)
        }
    }
    if(open)Code(f.optJSONArray("lines").strings().joinToString("\n"))
}
@Composable fun Table(rows:List<String>){
    val all=rows.map{r->r.trim().trim('|').split('|').map{it.trim()}}
    val align=all.getOrNull(1)?.takeIf{it.all{v->v.matches(Regex(":?-+:?"))}}
    val data=all.filterIndexed{i,_->i!=1||align==null}.map{r->r.map{inline(it)}}
    val want=(0 until data.maxOf{it.size}).map{j->(data.maxOf{r->r.getOrNull(j)?.text.orEmpty().sumOf{if(it.code>255)17L else 10L}}+26).coerceIn(82,340).toInt()}
    // 放得下就按内容宽，放不下先压窄各列，实在太多列才左右滑
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val room=maxWidth.value/want.sum()
        val widths=if(room<1)want.map{maxOf(96f,it*room)} else want.map{it.toFloat()}
        Column(Modifier.clip(RoundedCornerShape(14.dp)).horizontalScroll(rememberScrollState())){
            data.forEachIndexed{i,row->
                if(i>0)Box(Modifier.width(widths.sum().dp).height(1.dp).background(Edge))
                Row(Modifier.background(if(i==0)Wash else Clear)){
                    widths.forEachIndexed{j,w->
                        val a=align?.getOrNull(j).orEmpty()
                        val v=row.getOrNull(j)?:AnnotatedString("")
                        val pos=when{a.startsWith(":")&&a.endsWith(":")->TextAlign.Center;a.endsWith(":")||v.text.removeSuffix("%").toDoubleOrNull()!=null->TextAlign.Right;else->TextAlign.Left}
                        BasicText(v,Modifier.width(w.dp).padding(13.dp,10.dp),style=TextStyle(fontSize=16.sp,lineHeight=23.sp,color=Ink,textAlign=pos,fontWeight=if(i==0)FontWeight.Bold else FontWeight.Normal))
                    }
                }
            }
        }
    }
}
private val listed=Regex("""^(\s*)([-*+•]|\d+[.)、])\s+(.+)$""")
private val ruled=Regex("""^\s*(?:-{3,}|\*{3,}|_{3,})\s*$""")
private val titled=Regex("""^\*\*[^*]+\*\*[：:]?$""")
// 主次靠三样东西分开：标题大而粗、上面留空多；正文常规字重；列表悬挂缩进，序号用强调色
@Composable fun RichText(message:String,size:Int=17,color:Color=Ink,accent:Color=Blue)=Column(Modifier.fillMaxWidth()){
    val rows=remember(message){message.trim().lines()}
    var i=0
    var first=true
    var loose=false
    var indent=0
    while(i<rows.size){
        val raw=rows[i++].trimEnd()
        val line=raw.trim()
        if(line==""){loose=true;continue}
        val item=listed.matchEntire(raw)
        val table=line.startsWith("|")||line.contains('|')&&rows.getOrNull(i)?.matches(Regex("[ |:-]+"))==true
        val fence=line.startsWith("~~~")||line.startsWith("\u0060\u0060\u0060")
        val level=if(line.startsWith("#"))line.takeWhile{it=='#'}.length else 0
        val title=titled.matches(line)
        fun gap(n:Int)=Modifier.padding(top=if(first)0.dp else n.dp)
        when{
            fence->{
                val start=i
                while(i<rows.size&&!rows[i].trim().startsWith(line.take(3)))i++
                Box(gap(12)){Code(rows.subList(start,i).joinToString("\n"))};i++
            }
            table->{
                val start=i-1
                while(i<rows.size&&rows[i].contains('|'))i++
                Box(gap(12)){Table(rows.subList(start,i))}
            }
            line=="\\["||line=="\$\$"->{
                val end=if(line=="\\[")"\\]" else line
                val start=i
                while(i<rows.size&&rows[i].trim()!=end)i++
                Paragraph(line+rows.subList(start,i).joinToString(" ")+end,size,color,mod=gap(12));i++
            }
            level>0->Paragraph(line.trimStart('#',' ').replace("**",""),if(level<3)size+5 else size+2,color,true,gap(if(level<3)24 else 18))
            title->Paragraph(line.replace("**",""),size+1,color,true,gap(16))
            ruled.matches(line)->Box(gap(16).fillMaxWidth().height(1.dp).background(Edge))
            item!=null->{
                val (space,mark,body)=item.destructured
                val step=(space.replace("\t","  ").length/2).coerceAtMost(3)
                indent=step*22+26
                Row(gap(if(loose)8 else 3).padding(start=(step*22).dp)){
                    if(mark[0].isDigit())Paragraph(mark,size,accent,true,Modifier.widthIn(min=26.dp).padding(end=6.dp))
                    else Canvas(Modifier.width(26.dp).height((size*1.6f).dp)){drawCircle(accent.copy(alpha=if(step==0)1f else .5f),(if(step==0)3f else 2.5f).dp.toPx(),Offset(7.dp.toPx(),this.size.height/2))}
                    Paragraph(body.removePrefix("[ ] ").removePrefix("[x] "),size,color,mod=Modifier.weight(1f))
                }
            }
            line.startsWith(">")->{
                val start=i-1
                while(i<rows.size&&rows[i].trim().startsWith(">"))i++
                Column(gap(12).drawBehind{drawRoundRect(accent.copy(alpha=.35f),size=Size(3.dp.toPx(),this.size.height),cornerRadius=CornerRadius(2.dp.toPx()))}.padding(start=16.dp)){
                    rows.subList(start,i).map{it.trim().trimStart('>',' ')}.filter{it!=""}.forEach{Paragraph(it,size-1,Muted)}
                }
            }
            // 列表项下面缩进的续行，和那一项对齐
            else->Paragraph(line,size,color,mod=gap(if(loose)10 else 2).padding(start=if(raw.startsWith("  ")&&indent>0)indent.dp else 0.dp))
        }
        if(item==null&&!raw.startsWith("  "))indent=0
        first=false;loose=false
    }
}
private val cache=object:android.util.LruCache<String,android.graphics.Bitmap>(48*1024*1024){
    override fun sizeOf(key:String,value:android.graphics.Bitmap)=value.byteCount
}
@Composable fun Preview(img:JSONObject,open:()->Unit){
    val id=img.text("id")
    val thumb=remember(id){runCatching{val b=Base64.decode(img.text("thumb"),0);BitmapFactory.decodeByteArray(b,0,b.size).asImageBitmap()}.getOrNull()}
    val shape=RoundedCornerShape(20.dp)
    FocusBox(shape,surface=Modifier.background(Wash,shape),onClick=open,contentAlignment=Alignment.CenterStart){
        Row(Modifier.padding(start=8.dp,top=8.dp,bottom=8.dp,end=22.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){
            thumb?.let{Image(it,null,Modifier.size(124.dp,70.dp).clip(RoundedCornerShape(13.dp)),contentScale=ContentScale.Crop)}
            Column{Label(img.text("name"),16,Ink,true);Label(if(cache.get(id)==null)img.text("sizeLabel")+"，点开加载" else "已加载",14,Muted)}
        }
    }
}
@Composable fun Viewer(d:Desk,h:Link,id:String,name:String){
    var image by remember(id){mutableStateOf(cache.get(id))}
    var failed by remember(id){mutableStateOf(false)}
    LaunchedEffect(id){
        if(image==null)runCatching{h.image(id)}.onSuccess{cache.put(id,it);image=it}.onFailure{failed=true}
    }
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Head(d,name,"来自 "+h.name)
        Box(Modifier.weight(1f).fillMaxWidth().plate(40).padding(14.dp).clip(RoundedCornerShape(28.dp)),contentAlignment=Alignment.Center){
            image?.let{Image(it.asImageBitmap(),null,Modifier.fillMaxSize())}?:if(failed)Label("没能取到原图，请检查电脑连接后返回重试。",17,Muted) else Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                Ring(null,Blue,36);Label("正在从那台电脑取原图",16,Muted)
            }
        }
    }
}
